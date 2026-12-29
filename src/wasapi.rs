//! WASAPI loopback 采集（桌面字幕与「选择应用」音频会话列表）。
//!
//! 真壳 `apps/windows/src-tauri/src/wasapi.rs` 的同口径实现：默认输出设备混音回环
//! （16000 Hz 单声道重采样 + 7 kHz 低通）以及按进程树的 loopback 采集。非 Windows
//! 平台显式返回「不支持」，由页面按平台能力展示原因。

#[cfg(windows)]
mod imp {
    use std::ffi::c_void;
    use std::ptr;
    use std::sync::Arc;
    use std::sync::atomic::{AtomicBool, Ordering};

    use windows::Win32::Foundation::CloseHandle;
    use windows::Win32::Media::Audio::{
        AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_LOOPBACK, AUDIOCLIENT_ACTIVATION_PARAMS,
        AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK, AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS,
        AudioSessionStateActive, IActivateAudioInterfaceAsyncOperation,
        IActivateAudioInterfaceCompletionHandler, IActivateAudioInterfaceCompletionHandler_Impl,
        IAudioCaptureClient, IAudioClient, IAudioSessionControl2, IAudioSessionManager2,
        IMMDeviceEnumerator, MMDeviceEnumerator, PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
        VIRTUAL_AUDIO_DEVICE_PROCESS_LOOPBACK, WAVEFORMATEX, WAVEFORMATEXTENSIBLE, eConsole,
        eRender,
    };
    use windows::Win32::System::Com::StructuredStorage::PROPVARIANT;
    use windows::Win32::System::Com::{
        BLOB, CLSCTX_ALL, COINIT_MULTITHREADED, CoCreateInstance, CoTaskMemFree,
    };
    use windows::Win32::System::Threading::{
        OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
        QueryFullProcessImageNameW,
    };
    use windows::Win32::System::Variant::VT_BLOB;
    use windows::core::implement;
    use windows::core::{Interface, PWSTR};

    const WAVE_FORMAT_PCM: u16 = 1;
    const WAVE_FORMAT_IEEE_FLOAT: u16 = 3;
    const WAVE_FORMAT_EXTENSIBLE: u16 = 0xFFFE;

    /// `GetMixFormat` 返回的 `CoTaskMem` 指针守卫：任何错误分支都会自动释放。
    struct TaskMem(*mut c_void);
    impl Drop for TaskMem {
        fn drop(&mut self) {
            if !self.0.is_null() {
                // SAFETY: 指针来自 GetMixFormat 的 CoTaskMemAlloc，只释放一次。
                unsafe { CoTaskMemFree(Some(self.0)) };
            }
        }
    }

    #[implement(IActivateAudioInterfaceCompletionHandler)]
    struct ActivationHandler {
        done: Arc<AtomicBool>,
    }

    impl IActivateAudioInterfaceCompletionHandler_Impl for ActivationHandler_Impl {
        fn ActivateCompleted(
            &self,
            _op: windows::core::Ref<'_, IActivateAudioInterfaceAsyncOperation>,
        ) -> windows::core::Result<()> {
            self.done.store(true, Ordering::SeqCst);
            Ok(())
        }
    }

    #[derive(Clone)]
    pub struct AudioSessionInfo {
        pub pid: u32,
        pub name: String,
        pub active: bool,
    }

    fn process_name(pid: u32) -> String {
        if pid == 0 {
            return String::new();
        }
        // SAFETY: OpenProcess 只查询镜像名，失败返回 Err 分支；句柄在函数返回前 CloseHandle。
        unsafe {
            let Ok(handle) = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) else {
                return String::new();
            };
            let mut buf = [0u16; 512];
            let mut len = buf.len() as u32;
            let ok = QueryFullProcessImageNameW(
                handle,
                PROCESS_NAME_WIN32,
                PWSTR(buf.as_mut_ptr()),
                &mut len,
            )
            .is_ok();
            let _ = CloseHandle(handle);
            if !ok || len == 0 {
                return String::new();
            }
            let full = String::from_utf16_lossy(&buf[..len as usize]);
            std::path::Path::new(&full)
                .file_name()
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or(full)
        }
    }

    pub fn audio_sessions() -> Result<Vec<AudioSessionInfo>, String> {
        // SAFETY: CoInitializeEx 可在当前线程重复调用（返回 RPC_E_CHANGED_MODE 时忽略）；
        // 下面所有 COM 调用都在同一线程，接口引用计数由 windows crate 管理。
        unsafe {
            let _ = windows::Win32::System::Com::CoInitializeEx(None, COINIT_MULTITHREADED);
            let enumerator: IMMDeviceEnumerator =
                CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                    .map_err(|e| format!("创建设备枚举器失败：{e}"))?;
            let device = enumerator
                .GetDefaultAudioEndpoint(eRender, eConsole)
                .map_err(|e| format!("没有默认播放设备：{e}"))?;
            let manager: IAudioSessionManager2 = device
                .Activate(CLSCTX_ALL, None)
                .map_err(|e| format!("打开音频会话管理器失败：{e}"))?;
            let list = manager
                .GetSessionEnumerator()
                .map_err(|e| format!("取会话列表失败：{e}"))?;
            let count = list
                .GetCount()
                .map_err(|e| format!("读会话数量失败：{e}"))?;
            let mut out: Vec<AudioSessionInfo> = Vec::new();
            for i in 0..count {
                let Ok(ctrl) = list.GetSession(i) else {
                    continue;
                };
                let Ok(ctrl2) = ctrl.cast::<IAudioSessionControl2>() else {
                    continue;
                };
                let pid = ctrl2.GetProcessId().unwrap_or(0);
                if pid == 0 || pid == std::process::id() {
                    continue;
                }
                if out.iter().any(|s| s.pid == pid) {
                    continue;
                }
                let active = ctrl
                    .GetState()
                    .map(|s| s.0 == AudioSessionStateActive.0)
                    .unwrap_or(false);
                let name = process_name(pid);
                if name.is_empty() {
                    continue;
                }
                out.push(AudioSessionInfo { pid, name, active });
            }
            out.sort_by(|a, b| {
                (!a.active, a.name.to_lowercase()).cmp(&(!b.active, b.name.to_lowercase()))
            });
            Ok(out)
        }
    }

    pub struct Capture {
        client: IAudioClient,
        capture: IAudioCaptureClient,
        pub device_id: String,
        pub channels: usize,
        pub is_float: bool,
        pub bits: u16,
        step: f64,
        phase: f64,
        lp: Option<Biquad>,
    }

    impl Capture {
        /// 默认输出设备的系统混音回环采集。
        pub fn open() -> Result<Capture, String> {
            // SAFETY: 本函数初始化 COM、枚举起默认渲染设备并 QueryInterface；所有接口由
            // windows crate 的 RAII 包装持有，CoTaskMemFree 只释放 GetMixFormat 返回的指针一次。
            unsafe {
                let _ = windows::Win32::System::Com::CoInitializeEx(None, COINIT_MULTITHREADED);
                let enumerator: IMMDeviceEnumerator =
                    CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                        .map_err(|e| format!("创建设备枚举器失败：{e}"))?;
                let device = enumerator
                    .GetDefaultAudioEndpoint(eRender, eConsole)
                    .map_err(|e| format!("没有默认播放设备：{e}"))?;
                let device_id = device.GetId().map(pwstr_to_string).unwrap_or_default();
                let client: IAudioClient = device
                    .Activate(CLSCTX_ALL, None)
                    .map_err(|e| format!("打开播放设备失败：{e}"))?;
                let fmt = client
                    .GetMixFormat()
                    .map_err(|e| format!("读取混音格式失败：{e}"))?;
                let _fmt_guard = TaskMem(fmt.cast());
                // SAFETY: GetMixFormat 返回指向 WAVEFORMATEX 族的有效指针，按 cbSize 判断
                // 是否扩展格式后再读对应结构；只读不写。
                let wf = ptr::read_unaligned(fmt as *const WAVEFORMATEX);
                let tag = wf.wFormatTag;
                let mut channels = wf.nChannels as usize;
                let mut bits = wf.wBitsPerSample;
                let mut is_float = tag == WAVE_FORMAT_IEEE_FLOAT;
                let mut is_pcm16 = tag == WAVE_FORMAT_PCM && bits == 16;
                let mut is_pcm32 = tag == WAVE_FORMAT_PCM && bits == 32;
                if tag == WAVE_FORMAT_EXTENSIBLE {
                    if wf.cbSize < 22 {
                        return Err("EXTENSIBLE 格式缺子格式信息".to_string());
                    }
                    // SAFETY: 上面已按 cbSize 确认扩展区足够容纳 WAVEFORMATEXTENSIBLE。
                    let ext = ptr::read_unaligned(fmt as *const WAVEFORMATEXTENSIBLE);
                    channels = ext.Format.nChannels as usize;
                    bits = ext.Format.wBitsPerSample;
                    match ext.SubFormat.data1 {
                        3 => {
                            is_float = true;
                            is_pcm16 = false;
                            is_pcm32 = false;
                        }
                        1 => {
                            is_float = false;
                            is_pcm16 = bits == 16;
                            is_pcm32 = bits == 32;
                        }
                        other => {
                            return Err(format!("不支持的混音子格式 data1={other}"));
                        }
                    }
                }
                if !(is_float || is_pcm16 || is_pcm32) {
                    return Err(format!(
                        "不支持的混音格式 tag={tag} bits={bits} ch={channels}"
                    ));
                }
                client
                    .Initialize(
                        AUDCLNT_SHAREMODE_SHARED,
                        AUDCLNT_STREAMFLAGS_LOOPBACK,
                        0,
                        0,
                        fmt,
                        None,
                    )
                    .map_err(|e| format!("初始化 loopback 失败：{e}"))?;
                let capture: IAudioCaptureClient = client
                    .GetService()
                    .map_err(|e| format!("取捕获接口失败：{e}"))?;
                client.Start().map_err(|e| format!("启动采集失败：{e}"))?;
                let src_rate = wf.nSamplesPerSec;
                let step = src_rate as f64 / 16000.0;
                let lp = if src_rate > 16000 {
                    Some(Biquad::lowpass(7000.0, src_rate as f64))
                } else {
                    None
                };
                Ok(Capture {
                    client,
                    capture,
                    device_id,
                    channels,
                    is_float,
                    bits,
                    step,
                    phase: 0.0,
                    lp,
                })
            }
        }

        /// 仅采集指定进程树（含子进程）的音频回环。
        #[allow(clippy::field_reassign_with_default)]
        pub fn open_process(pid: u32) -> Result<Capture, String> {
            // SAFETY: 进程 loopback 通过 ActivateAudioInterfaceAsync 激活；激活参数与回调接口
            // 在等待完成期间保持存活（局部 Box / RAII），成功后正常释放，超时才转入系统异步回调
            // 的保活路径（否则系统稍后读参数/回调会踩已释放内存）。
            unsafe {
                let _ = windows::Win32::System::Com::CoInitializeEx(None, COINIT_MULTITHREADED);
                let mut params = Box::new(AUDIOCLIENT_ACTIVATION_PARAMS::default());
                params.ActivationType = AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK;
                params.Anonymous.ProcessLoopbackParams = AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS {
                    TargetProcessId: pid,
                    ProcessLoopbackMode: PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
                };
                let mut pv = Box::new(PROPVARIANT::default());
                {
                    let inner = &mut *pv.Anonymous.Anonymous;
                    inner.vt = VT_BLOB;
                    inner.Anonymous.blob = BLOB {
                        cbSize: std::mem::size_of::<AUDIOCLIENT_ACTIVATION_PARAMS>() as u32,
                        pBlobData: &mut *params as *mut AUDIOCLIENT_ACTIVATION_PARAMS as *mut u8,
                    };
                }
                let done = Arc::new(AtomicBool::new(false));
                let handler: IActivateAudioInterfaceCompletionHandler =
                    ActivationHandler { done: done.clone() }.into();
                let op =
                    activate_audio_interface_async_compat(&IAudioClient::IID, Some(&pv), &handler)?;
                for _ in 0..400 {
                    if done.load(Ordering::SeqCst) {
                        break;
                    }
                    std::thread::sleep(std::time::Duration::from_millis(10));
                }
                if !done.load(Ordering::SeqCst) {
                    // 异步激活可能稍后才回调；此时这些对象仍被系统引用，不能释放。
                    std::mem::forget(params);
                    std::mem::forget(pv);
                    std::mem::forget(handler);
                    std::mem::forget(op);
                    return Err("等待进程 loopback 激活超时".to_string());
                }
                let mut hr = windows::core::HRESULT(0);
                let mut unk: Option<windows::core::IUnknown> = None;
                op.GetActivateResult(&mut hr, &mut unk)
                    .map_err(|e| format!("取进程 loopback 激活结果失败：{e}"))?;
                if hr.is_err() {
                    return Err(format!("进程 loopback 激活返回错误：{hr:?}"));
                }
                let client: IAudioClient = unk
                    .ok_or_else(|| "进程 loopback 没有返回接口".to_string())?
                    .cast()
                    .map_err(|e| format!("进程 loopback 接口转换失败：{e}"))?;
                let mut chosen: Option<WAVEFORMATEX> = None;
                for (tag, bits, rate, ch) in [
                    (WAVE_FORMAT_PCM, 16u16, 48000u32, 2u16),
                    (WAVE_FORMAT_PCM, 16, 44100, 2),
                    (WAVE_FORMAT_IEEE_FLOAT, 32, 48000, 2),
                ] {
                    let block = ch * bits / 8;
                    let wf = WAVEFORMATEX {
                        wFormatTag: tag,
                        nChannels: ch,
                        nSamplesPerSec: rate,
                        nAvgBytesPerSec: rate * block as u32,
                        nBlockAlign: block,
                        wBitsPerSample: bits,
                        cbSize: 0,
                    };
                    if client
                        .Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            AUDCLNT_STREAMFLAGS_LOOPBACK,
                            0,
                            0,
                            &wf,
                            None,
                        )
                        .is_ok()
                    {
                        chosen = Some(wf);
                        break;
                    }
                }
                let wf = chosen
                    .ok_or_else(|| "进程 loopback 初始化失败：常见格式都不被接受".to_string())?;
                let tag = wf.wFormatTag;
                let channels = wf.nChannels as usize;
                let bits = wf.wBitsPerSample;
                let is_float = tag == WAVE_FORMAT_IEEE_FLOAT;
                let src_rate = wf.nSamplesPerSec;
                let capture: IAudioCaptureClient = client
                    .GetService()
                    .map_err(|e| format!("取进程捕获接口失败：{e}"))?;
                client
                    .Start()
                    .map_err(|e| format!("启动进程 loopback 失败：{e}"))?;
                let step = src_rate as f64 / 16000.0;
                let lp = if src_rate > 16000 {
                    Some(Biquad::lowpass(7000.0, src_rate as f64))
                } else {
                    None
                };
                Ok(Capture {
                    client,
                    capture,
                    device_id: format!("pid:{pid}"),
                    channels,
                    is_float,
                    bits,
                    step,
                    phase: 0.0,
                    lp,
                })
            }
        }

        pub fn pump(&mut self, out: &mut Vec<f32>) -> Result<usize, String> {
            let mut produced = 0usize;
            loop {
                // SAFETY: GetNextPacketSize 只读接口内部状态，无指针参数。
                let packet = unsafe { self.capture.GetNextPacketSize() }
                    .map_err(|e| format!("读包大小失败：{e}"))?;
                if packet == 0 {
                    break;
                }
                let mut data: *mut u8 = ptr::null_mut();
                let mut frames = 0u32;
                let mut flags = 0u32;
                // SAFETY: GetBuffer 返回的 data 指针在下一次 ReleaseBuffer 前有效；
                // 以下仅在 frames 范围内读取，并在同一轮末尾调用 ReleaseBuffer(frames)。
                unsafe {
                    self.capture
                        .GetBuffer(&mut data, &mut frames, &mut flags, None, None)
                        .map_err(|e| format!("取音频包失败（设备可能已变更）：{e}"))?;
                }
                let before = out.len();
                if frames > 0 {
                    let silent = flags & 0x2 != 0;
                    if silent || data.is_null() {
                        // 静音包同样要过重采样器：一帧输入只产出一帧/step 个 16k 样本。
                        // 以前直接 push `frames` 个零，48k 下会比有声包多约 3 倍样本，
                        // 实时字幕/ASR 时间轴会瞬间漂移，低通状态也会断掉。
                        resample_into(
                            &mut self.phase,
                            self.step,
                            &mut self.lp,
                            frames as usize,
                            |_| 0.0,
                            out,
                        );
                    } else {
                        // SAFETY: data 指向 frames 帧、channels 声道的混音数据，格式由打开
                        // 时按 is_float/bits 分支确认；convert 按同一帧布局读取。
                        unsafe { self.convert(data, frames, out) };
                    }
                    produced += out.len() - before;
                }
                // SAFETY: 释放上面 GetBuffer 拿到的 frames 帧；每包只释放一次。
                unsafe { self.capture.ReleaseBuffer(frames) }
                    .map_err(|e| format!("释放音频包失败：{e}"))?;
            }
            Ok(produced)
        }

        unsafe fn convert(&mut self, data: *mut u8, frames: u32, out: &mut Vec<f32>) {
            let ch = self.channels.max(1);
            let is_float = self.is_float;
            let bits = self.bits;
            let data = data as *const u8;
            resample_into(
                &mut self.phase,
                self.step,
                &mut self.lp,
                frames as usize,
                |f| {
                    let mut sum = 0.0f32;
                    for c in 0..ch {
                        let idx = f * ch + c;
                        let s = if is_float {
                            // SAFETY: 调用方按 is_float 保证 data 为 f32 数组且长度覆盖 frames*ch。
                            unsafe { *(data as *const f32).add(idx) }
                        } else if bits == 16 {
                            // SAFETY: 同上，位深 16 时布局为 i16 数组。
                            (unsafe { *(data as *const i16).add(idx) } as f32) / 32768.0
                        } else {
                            // SAFETY: 同上，位深 32 整数时布局为 i32 数组。
                            (unsafe { *(data as *const i32).add(idx) } as f32) / 2147483648.0
                        };
                        sum += s;
                    }
                    sum / ch as f32
                },
                out,
            );
        }

        pub fn stop(&self) {
            // SAFETY: Stop 只通知音频引擎停止当前流，接口由 self.client 持有。
            unsafe {
                let _ = self.client.Stop();
            }
        }
    }

    impl Drop for Capture {
        fn drop(&mut self) {
            // SAFETY: 析构前停止采集，避免后台线程还在写已释放的捕获客户端。
            unsafe {
                let _ = self.client.Stop();
            }
        }
    }

    /// 调用 `ActivateAudioInterfaceAsync(VIRTUAL_AUDIO_DEVICE_PROCESS_LOOPBACK, ...)` 的薄包装。
    fn activate_audio_interface_async_compat(
        iid: &windows::core::GUID,
        params: Option<&PROPVARIANT>,
        handler: &IActivateAudioInterfaceCompletionHandler,
    ) -> Result<IActivateAudioInterfaceAsyncOperation, String> {
        // SAFETY: 参数是常量虚拟设备 id 与有效的 PROPVARIANT/handler 引用；返回的操作对象
        // 为 COM 接口拥有，不借用入参内存。
        unsafe {
            windows::Win32::Media::Audio::ActivateAudioInterfaceAsync(
                VIRTUAL_AUDIO_DEVICE_PROCESS_LOOPBACK,
                iid,
                params.map(|p| p as *const _),
                handler,
            )
            .map_err(|e| format!("发起进程 loopback 激活失败：{e}"))
        }
    }

    pub fn default_render_id() -> Result<String, String> {
        // SAFETY: 仅查询默认渲染设备 id，字符串指针立即复制并 CoTaskMemFree。
        unsafe {
            let enumerator: IMMDeviceEnumerator =
                CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                    .map_err(|e| format!("创建设备枚举器失败：{e}"))?;
            let device = enumerator
                .GetDefaultAudioEndpoint(eRender, eConsole)
                .map_err(|e| format!("没有默认播放设备：{e}"))?;
            device
                .GetId()
                .map(pwstr_to_string)
                .map_err(|e| format!("读设备 id 失败：{e}"))
        }
    }

    fn pwstr_to_string(p: PWSTR) -> String {
        // SAFETY: GetId 返回以 NUL 结尾的 CoTaskMem 字符串；先扫到 NUL 再切片复制，
        // 最后释放一次。p.0 为空时直接返回空串。
        unsafe {
            if p.0.is_null() {
                return String::new();
            }
            let mut len = 0usize;
            while *(p.0 as *const u16).add(len) != 0 {
                len += 1;
            }
            let s = String::from_utf16_lossy(std::slice::from_raw_parts(p.0 as *const u16, len));
            CoTaskMemFree(Some(p.0 as *const c_void));
            s
        }
    }

    /// 把 `frames` 个单声道输入样本经低通 + 线性相位重采样到 16 kHz。
    /// 有声包与 `AUDCLNT_BUFFERFLAGS_SILENT` 静音包共用同一条路径，保证输出样本数只由
    /// 输入帧数与本包 `step` 决定，不会因为静音把时间轴拉长。
    fn resample_into(
        phase: &mut f64,
        step: f64,
        lp: &mut Option<Biquad>,
        frames: usize,
        mut sample: impl FnMut(usize) -> f32,
        out: &mut Vec<f32>,
    ) {
        for f in 0..frames {
            let mono = sample(f);
            let filtered = match lp {
                Some(lp) => lp.process(mono),
                None => mono,
            };
            *phase += 1.0;
            while *phase >= step {
                *phase -= step;
                out.push(filtered);
            }
        }
    }

    struct Biquad {
        b0: f32,
        b1: f32,
        b2: f32,
        a1: f32,
        a2: f32,
        z1: f32,
        z2: f32,
    }

    impl Biquad {
        fn lowpass(fc: f64, fs: f64) -> Biquad {
            let w0 = 2.0 * std::f64::consts::PI * fc / fs;
            let cos = w0.cos();
            let alpha = w0.sin() / (2.0 * std::f64::consts::FRAC_1_SQRT_2);
            let a0 = 1.0 + alpha;
            Biquad {
                b0: ((1.0 - cos) / 2.0 / a0) as f32,
                b1: ((1.0 - cos) / a0) as f32,
                b2: ((1.0 - cos) / 2.0 / a0) as f32,
                a1: (-2.0 * cos / a0) as f32,
                a2: ((1.0 - alpha) / a0) as f32,
                z1: 0.0,
                z2: 0.0,
            }
        }

        fn process(&mut self, x: f32) -> f32 {
            let y = self.b0 * x + self.z1;
            self.z1 = self.b1 * x - self.a1 * y + self.z2;
            self.z2 = self.b2 * x - self.a2 * y;
            y
        }
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        /// 48 kHz 一个 10 ms 包是 480 帧，应稳定产出 160 个 16 kHz 样本；
        /// 静音包与有声包必须完全同口径（原来静音包塞 480 个零，时间轴直接 3 倍速）。
        #[test]
        fn silent_and_audible_packets_produce_same_16k_count() {
            let mut p1 = 0.0;
            let mut lp1 = Some(Biquad::lowpass(7000.0, 48000.0));
            let mut audible = Vec::new();
            resample_into(
                &mut p1,
                3.0,
                &mut lp1,
                480,
                |i| (i as f32 * 0.05).sin(),
                &mut audible,
            );

            let mut p2 = 0.0;
            let mut lp2 = Some(Biquad::lowpass(7000.0, 48000.0));
            let mut silent = Vec::new();
            resample_into(&mut p2, 3.0, &mut lp2, 480, |_| 0.0, &mut silent);

            assert_eq!(audible.len(), 160);
            assert_eq!(silent.len(), audible.len());
            assert!(silent.iter().all(|v| v.abs() < 1e-6));
        }

        /// 44.1 kHz 非整数步长下，静音包也要与有声包同长度，且相位跨包连续。
        #[test]
        fn silent_resampling_keeps_fractional_phase() {
            let step = 44100.0 / 16000.0;
            let mut p1 = 0.0;
            let mut p2 = 0.0;
            let mut lp1 = None;
            let mut lp2 = None;
            let mut a = Vec::new();
            let mut b = Vec::new();
            for _ in 0..10 {
                resample_into(&mut p1, step, &mut lp1, 441, |_| 0.3, &mut a);
                resample_into(&mut p2, step, &mut lp2, 441, |_| 0.0, &mut b);
            }
            assert_eq!(a.len(), b.len());
            assert!(
                (a.len() as i32 - 1600).abs() <= 2,
                "10×441 帧≈1.6k 样本，实际 {}",
                b.len()
            );
        }
    }
}

#[cfg(not(windows))]
mod imp {
    #[derive(Clone)]
    pub struct AudioSessionInfo {
        pub pid: u32,
        pub name: String,
        pub active: bool,
    }

    pub fn audio_sessions() -> Result<Vec<AudioSessionInfo>, String> {
        Err("桌面字幕仅支持 Windows".to_string())
    }

    pub struct Capture;

    impl Capture {
        pub fn open() -> Result<Capture, String> {
            Err("桌面字幕仅支持 Windows".to_string())
        }
        pub fn open_process(_pid: u32) -> Result<Capture, String> {
            Err("桌面字幕仅支持 Windows".to_string())
        }
        pub fn pump(&mut self, _out: &mut Vec<f32>) -> Result<usize, String> {
            Err("桌面字幕仅支持 Windows".to_string())
        }
        pub fn stop(&self) {}
    }

    pub fn default_render_id() -> Result<String, String> {
        Err("桌面字幕仅支持 Windows".to_string())
    }
}

pub use imp::{AudioSessionInfo, Capture, audio_sessions, default_render_id};

/// 当前平台是否声明了桌面字幕能力（Windows 上由 COM 流真实探测设备）。
pub fn available() -> bool {
    cfg!(windows)
}
