//! Windows 桌面壁纸层（WorkerW）。
//!
//! 思路取自 Folia `packaging/windows/wallpaper-helper/src/attach.rs`：
//! - 双探测：Win10/早期 Win11 的顶层 WorkerW（classic）+ Win11 24H2+ 提升桌面下 Progman 的子 WorkerW（raised）；
//! - 只有所有 WorkerW 都不存在时才发 `0x052C`，避免 Explorer 反复重建层级（Seelen 踩过的循环陷阱）；
//! - 挂载前先确定窗口所在显示器，再按 DPI 物理像素把窗口铺满该显示器并用父窗口客户区坐标换算；
//! - 退出时解除父子关系、还原因子样式并整块重绘 WorkerW，避免残影留在桌面。
//!
//! 通过环境变量 `MYT_DESKTOP_WP=1` 启动的独立进程会挂在桌面图标下面，以全屏字幕壁纸运行；
//! 非 Windows 平台为空实现，不影响其它平台编译。

#[cfg(windows)]
mod imp {
    use windows_sys::Win32::Foundation::{BOOL, HWND, LPARAM, POINT, RECT};
    use windows_sys::Win32::Graphics::Gdi::{
        GetMonitorInfoW, InvalidateRect, MONITOR_DEFAULTTONEAREST, MONITORINFO, MonitorFromWindow,
        ScreenToClient, UpdateWindow,
    };
    use windows_sys::Win32::UI::HiDpi::{
        DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2, SetProcessDpiAwarenessContext,
        SetThreadDpiAwarenessContext,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        EnumChildWindows, EnumWindows, FindWindowExW, FindWindowW, GA_PARENT, GW_CHILD,
        GWL_EXSTYLE, GWL_STYLE, GetAncestor, GetClassNameW, GetWindow, GetWindowLongPtrW,
        GetWindowRect, HWND_TOP, SMTO_NORMAL, SPI_SETDESKWALLPAPER, SPIF_UPDATEINIFILE,
        SWP_ASYNCWINDOWPOS, SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, SWP_SHOWWINDOW,
        SendMessageTimeoutW, SetParent, SetWindowLongPtrW, SetWindowPos, SystemParametersInfoW,
        WS_CHILDWINDOW, WS_CLIPSIBLINGS, WS_EX_ACCEPTFILES, WS_EX_APPWINDOW, WS_EX_WINDOWEDGE,
    };

    const PROGMAN_SPAWN_WORKERW: u32 = 0x052C;
    const PROBE_RETRY_COUNT: u32 = 10;
    const PROBE_RETRY_DELAY_MS: u64 = 100;

    #[derive(Debug, Clone, Copy, PartialEq, Eq)]
    pub enum AttachMode {
        Classic,
        Raised,
    }

    impl AttachMode {
        pub fn as_str(self) -> &'static str {
            match self {
                AttachMode::Classic => "classic",
                AttachMode::Raised => "raised",
            }
        }
    }

    #[derive(Debug, Clone, Copy)]
    pub struct DesktopAttachment {
        pub hwnd: isize,
        pub worker: isize,
        pub mode: AttachMode,
    }

    fn wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    fn class_name(hwnd: isize) -> String {
        let mut buf = [0u16; 64];
        // SAFETY: buf 是有效可写的 64 个 UTF-16 槽位；hwnd 是调用方传入的窗口句柄。
        let n = unsafe { GetClassNameW(hwnd as HWND, buf.as_mut_ptr(), buf.len() as i32) };
        if n <= 0 {
            String::new()
        } else {
            String::from_utf16_lossy(&buf[..n as usize])
        }
    }

    fn find_progman() -> isize {
        let cls = wide("Progman");
        // SAFETY: 类名是 NUL 结尾的宽字符串，窗口名传空。
        unsafe { FindWindowW(cls.as_ptr(), std::ptr::null()) as isize }
    }

    fn find_child(parent: isize, class: &str) -> isize {
        let cls = wide(class);
        // SAFETY: parent 可为 0（桌面顶层），类名 NUL 结尾。
        unsafe {
            FindWindowExW(
                parent as HWND,
                std::ptr::null_mut(),
                cls.as_ptr(),
                std::ptr::null(),
            ) as isize
        }
    }

    fn rect_of(hwnd: isize) -> Option<RECT> {
        // SAFETY: RECT 全是 i32 字段，全零是合法初值。
        let mut r: RECT = unsafe { std::mem::zeroed() };
        // SAFETY: r 有效；hwnd 为桌面窗口句柄。
        if unsafe { GetWindowRect(hwnd as HWND, &mut r) } == 0 {
            None
        } else {
            Some(r)
        }
    }

    fn is_wallpaper_worker(hwnd: isize) -> bool {
        class_name(hwnd) == "WorkerW" && find_child(hwnd, "SHELLDLL_DefView") == 0
    }

    unsafe extern "system" fn enum_classic(hwnd: HWND, lparam: LPARAM) -> BOOL {
        // SAFETY: lparam 是调用方传入的 &mut Option<isize> 指针。
        unsafe {
            let slot = &mut *(lparam as *mut Option<isize>);
            if find_child(hwnd as isize, "SHELLDLL_DefView") != 0 {
                // 找到图标层所在的顶层窗口：它后面的下一个 WorkerW 就是壁纸层。
                let mut after = std::ptr::null_mut();
                let cls = wide("WorkerW");
                loop {
                    let w =
                        FindWindowExW(std::ptr::null_mut(), after, cls.as_ptr(), std::ptr::null())
                            as isize;
                    if w == 0 {
                        break;
                    }
                    if is_wallpaper_worker(w) {
                        *slot = Some(w);
                        return 0;
                    }
                    after = w as HWND;
                }
            }
        }
        1
    }

    fn probe_classic() -> Option<isize> {
        let mut found: Option<isize> = None;
        // SAFETY: 回调只在本调用期间写 found 指针指向的栈变量。
        unsafe {
            EnumWindows(
                Some(enum_classic),
                &mut found as *mut Option<isize> as isize,
            );
        }
        found
    }

    struct Scan {
        mode: AttachMode,
        found: Vec<(isize, AttachMode)>,
    }

    unsafe extern "system" fn enum_collect(hwnd: HWND, lparam: LPARAM) -> BOOL {
        // SAFETY: lparam 来自 collect_workers 的 &mut Scan。
        unsafe {
            let scan = &mut *(lparam as *mut Scan);
            if is_wallpaper_worker(hwnd as isize) {
                scan.found.push((hwnd as isize, scan.mode));
            }
        }
        1
    }

    fn collect_workers() -> Vec<(isize, AttachMode)> {
        let mut scan = Scan {
            mode: AttachMode::Classic,
            found: Vec::new(),
        };
        // SAFETY: 扫描结构体在两次枚举期间都存活，回调只写入它。
        unsafe {
            let lp = &mut scan as *mut Scan as isize;
            EnumWindows(Some(enum_collect), lp);
            let progman = find_progman();
            if progman != 0 {
                scan.mode = AttachMode::Raised;
                EnumChildWindows(progman as HWND, Some(enum_collect), lp);
            }
        }
        scan.found
    }

    fn probe_raised() -> Option<isize> {
        let progman = find_progman();
        if progman == 0 || find_child(progman, "SHELLDLL_DefView") == 0 {
            return None;
        }
        let mut attempts = 0;
        loop {
            let w = find_child(progman, "WorkerW");
            if w != 0 && is_wallpaper_worker(w) {
                return Some(w);
            }
            if attempts >= PROBE_RETRY_COUNT {
                return None;
            }
            attempts += 1;
            std::thread::sleep(std::time::Duration::from_millis(PROBE_RETRY_DELAY_MS));
        }
    }

    fn detect_worker() -> Option<(isize, AttachMode)> {
        if let Some(w) = probe_classic() {
            return Some((w, AttachMode::Classic));
        }
        probe_raised().map(|w| (w, AttachMode::Raised))
    }

    fn overlap_area(a: RECT, b: RECT) -> i64 {
        let w = (a.right.min(b.right) - a.left.max(b.left)) as i64;
        let h = (a.bottom.min(b.bottom) - a.top.max(b.top)) as i64;
        if w <= 0 || h <= 0 { 0 } else { w * h }
    }

    fn worker_for_monitor(monitor: isize) -> Option<(isize, AttachMode)> {
        if monitor == 0 {
            return None;
        }
        // SAFETY: MONITORINFO 是 POD，全零合法；随后填写 cbSize。
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
        // SAFETY: info.cbSize 已填写，monitor 为有效 HMONITOR。
        if unsafe { GetMonitorInfoW(monitor as _, &mut info) } == 0 {
            return None;
        }
        let m = info.rcMonitor;
        let area = (m.right - m.left) as i64 * (m.bottom - m.top) as i64;
        let mut best: Option<((isize, AttachMode), i64)> = None;
        for c in collect_workers() {
            let Some(r) = rect_of(c.0) else { continue };
            let ov = overlap_area(r, m);
            if ov * 10 < area * 8 {
                continue;
            }
            if best.is_none_or(|(_, b)| ov > b) {
                best = Some((c, ov));
            }
        }
        best.map(|(c, _)| c)
    }

    fn normalize_styles(hwnd: isize) {
        // SAFETY: 读写自己窗口的样式位；hwnd 有效。
        unsafe {
            let style = GetWindowLongPtrW(hwnd as HWND, GWL_STYLE) as u32;
            let style = (style | WS_CHILDWINDOW) & !WS_CLIPSIBLINGS;
            SetWindowLongPtrW(hwnd as HWND, GWL_STYLE, style as isize);
            let ex = GetWindowLongPtrW(hwnd as HWND, GWL_EXSTYLE) as u32;
            let ex = ex & !WS_EX_ACCEPTFILES & !WS_EX_APPWINDOW & !WS_EX_WINDOWEDGE;
            SetWindowLongPtrW(hwnd as HWND, GWL_EXSTYLE, ex as isize);
        }
    }

    fn restore_styles(hwnd: isize) {
        // SAFETY: 同 normalize_styles；恢复为可切换的顶层窗口样式。
        unsafe {
            let style = GetWindowLongPtrW(hwnd as HWND, GWL_STYLE) as u32;
            let style = (style & !WS_CHILDWINDOW) | 0x8000_0000;
            SetWindowLongPtrW(hwnd as HWND, GWL_STYLE, style as isize);
            let ex = GetWindowLongPtrW(hwnd as HWND, GWL_EXSTYLE) as u32;
            let ex = ex | WS_EX_APPWINDOW | WS_EX_WINDOWEDGE;
            SetWindowLongPtrW(hwnd as HWND, GWL_EXSTYLE, ex as isize);
        }
    }

    fn reassert_geometry_on_monitor(hwnd: isize, monitor: isize) {
        if monitor == 0 {
            return;
        }
        // SAFETY: 临时把线程切到 PMv2 物理像素坐标，避免缩放屏铺不满；结束后恢复原上下文。
        let prev =
            unsafe { SetThreadDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2) };
        // SAFETY: MONITORINFO 是 POD，全零合法；随后填写 cbSize。
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = std::mem::size_of::<MONITORINFO>() as u32;
        // SAFETY: info 已初始化 cbSize，monitor 为有效句柄。
        let ok = unsafe { GetMonitorInfoW(monitor as _, &mut info) } != 0;
        if ok {
            let r = info.rcMonitor;
            let mut origin = POINT {
                x: r.left,
                y: r.top,
            };
            // SAFETY: GetAncestor 返回父窗口（可能为空）；ScreenToClient 只对有效窗口调用。
            unsafe {
                let parent = GetAncestor(hwnd as HWND, GA_PARENT);
                if !parent.is_null() {
                    let _ = ScreenToClient(parent, &mut origin);
                }
                SetWindowPos(
                    hwnd as HWND,
                    std::ptr::null_mut(),
                    origin.x,
                    origin.y,
                    r.right - r.left,
                    r.bottom - r.top,
                    SWP_ASYNCWINDOWPOS | SWP_NOACTIVATE | SWP_NOZORDER | SWP_SHOWWINDOW,
                );
            }
        }
        if !prev.is_null() {
            // SAFETY: prev 是系统返回的上一个有效 DPI 上下文。
            unsafe {
                SetThreadDpiAwarenessContext(prev);
            }
        }
    }

    fn reassert_z_order_top(hwnd: isize) {
        // SAFETY: 仅把自己的窗口提到 WorkerW 子窗口栈顶。
        unsafe {
            SetWindowPos(
                hwnd as HWND,
                HWND_TOP,
                0,
                0,
                0,
                0,
                SWP_ASYNCWINDOWPOS | SWP_NOACTIVATE | SWP_NOMOVE | SWP_NOSIZE,
            );
        }
    }

    /// 进程启动时调用：让当前线程按物理像素计算窗口矩形（多显示器/150% 缩放不内缩）。
    pub fn ensure_dpi_awareness() {
        // SAFETY: 启动早期设置进程/线程 DPI 感知，无窗口依赖。
        unsafe {
            SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
            SetThreadDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
        }
    }

    /// 把 `hwnd` 挂到它所在显示器的桌面图标层下面。
    pub fn attach(hwnd: isize) -> Result<DesktopAttachment, String> {
        // SAFETY: 后续全部 API 都只操作该窗口句柄；调用方保证 hwnd 来自存活窗口。
        unsafe {
            if windows_sys::Win32::UI::WindowsAndMessaging::IsWindow(hwnd as HWND) == 0 {
                return Err("窗口句柄已失效".into());
            }
            ensure_dpi_awareness();
            let monitor = MonitorFromWindow(hwnd as HWND, MONITOR_DEFAULTTONEAREST) as isize;
            let mut worker = worker_for_monitor(monitor);
            if worker.is_none() {
                let progman = find_progman();
                if progman == 0 {
                    return Err("找不到 Progman".into());
                }
                let mut result: usize = 0;
                SendMessageTimeoutW(
                    progman as HWND,
                    PROGMAN_SPAWN_WORKERW,
                    0xD,
                    0x1,
                    SMTO_NORMAL,
                    1000,
                    &mut result,
                );
                let mut attempts = 0;
                loop {
                    worker = if monitor != 0 {
                        worker_for_monitor(monitor).or_else(detect_worker)
                    } else {
                        detect_worker()
                    };
                    if worker.is_some() || attempts >= PROBE_RETRY_COUNT {
                        break;
                    }
                    attempts += 1;
                    std::thread::sleep(std::time::Duration::from_millis(PROBE_RETRY_DELAY_MS));
                }
            }
            let (worker, mode) = worker.ok_or_else(|| "重试后仍未找到 WorkerW".to_string())?;
            normalize_styles(hwnd);
            SetParent(hwnd as HWND, worker as HWND);
            if GetAncestor(hwnd as HWND, GA_PARENT) as isize != worker {
                restore_styles(hwnd);
                return Err("SetParent 未生效".into());
            }
            reassert_geometry_on_monitor(hwnd, monitor);
            reassert_z_order_top(hwnd);
            Ok(DesktopAttachment { hwnd, worker, mode })
        }
    }

    /// 解除桌面挂载并还原窗口样式。
    pub fn detach(a: &DesktopAttachment) {
        // SAFETY: a.hwnd / a.worker 由 attach 得到；每次调用前检查窗口仍存活。
        unsafe {
            if windows_sys::Win32::UI::WindowsAndMessaging::IsWindow(a.hwnd as HWND) == 0 {
                return;
            }
            SetParent(a.hwnd as HWND, std::ptr::null_mut());
            restore_styles(a.hwnd);
            if windows_sys::Win32::UI::WindowsAndMessaging::IsWindow(a.worker as HWND) != 0 {
                let _ = InvalidateRect(a.worker as HWND, std::ptr::null(), 1);
                let _ = UpdateWindow(a.worker as HWND);
            }
        }
    }

    /// 挂载后每秒巡检：Explorer 重启/别的壁纸软件抢了层级就重新挂回去并铺满显示器。
    /// 返回的线程在窗口销毁后自然退出。
    pub fn spawn_keepalive(hwnd: isize) {
        crate::task::spawn("desktop-wp-watch", move || {
            let mut current: Option<DesktopAttachment> = None;
            let stop_file = crate::store::dir().join("desktop-wp.stop");
            loop {
                std::thread::sleep(std::time::Duration::from_secs(1));
                if stop_file.exists() {
                    let _ = std::fs::remove_file(&stop_file);
                    if let Some(a) = current {
                        detach(&a);
                    }
                    refresh_desktop_wallpaper();
                    crate::log_info!("desktop-wp", "收到停止信号，已还原桌面");
                    std::process::exit(0);
                }
                // SAFETY: 只查询该句柄是否还存在。
                if unsafe { windows_sys::Win32::UI::WindowsAndMessaging::IsWindow(hwnd as HWND) }
                    == 0
                {
                    break;
                }
                let alive = current.is_some_and(|a| {
                    // SAFETY: 检查父窗口是否仍是我们的 WorkerW。
                    unsafe { GetAncestor(hwnd as HWND, GA_PARENT) as isize == a.worker }
                });
                if alive {
                    if let Some(a) = current
                        && !is_topmost_child(hwnd, a.worker)
                    {
                        reassert_z_order_top(hwnd);
                    }
                    continue;
                }
                if current.is_some()
                    && let Some(a) = current
                {
                    // 父窗口丢了：先按普通窗口解绑再重挂。
                    // SAFETY: 句柄存活检查在上方。
                    unsafe {
                        SetParent(a.hwnd as HWND, std::ptr::null_mut());
                        restore_styles(a.hwnd);
                    }
                }
                match attach(hwnd) {
                    Ok(a) => {
                        crate::log_info!(
                            "desktop-wp",
                            "已挂入桌面壁纸层（{} WorkerW=0x{:x}）",
                            a.mode.as_str(),
                            a.worker
                        );
                        current = Some(a);
                    }
                    Err(e) => crate::log_warn!("desktop-wp", "挂载失败，1s 后重试：{e}"),
                }
            }
            if let Some(a) = current {
                detach(&a);
            }
        });
    }

    fn is_topmost_child(hwnd: isize, worker: isize) -> bool {
        // SAFETY: 查询 worker 的第一个子窗口是否是我们。
        unsafe { GetWindow(worker as HWND, GW_CHILD) as isize == hwnd }
    }

    /// 刷新桌面壁纸（离开桌面壁纸模式后让 Explorer 重画原壁纸）。
    pub fn refresh_desktop_wallpaper() {
        // SAFETY: 系统调用，空参数即重新应用当前桌面壁纸。
        unsafe {
            let _ = SystemParametersInfoW(
                SPI_SETDESKWALLPAPER,
                0,
                std::ptr::null_mut(),
                SPIF_UPDATEINIFILE,
            );
        }
    }
}

#[cfg(windows)]
pub use imp::{
    AttachMode, DesktopAttachment, attach, detach, ensure_dpi_awareness, refresh_desktop_wallpaper,
    spawn_keepalive,
};

#[cfg(not(windows))]
mod imp_stub {
    #[derive(Debug, Clone, Copy, PartialEq, Eq)]
    pub enum AttachMode {
        Classic,
        Raised,
    }
    #[derive(Debug, Clone, Copy)]
    pub struct DesktopAttachment {
        pub hwnd: isize,
        pub worker: isize,
        pub mode: AttachMode,
    }
    pub fn ensure_dpi_awareness() {}
    pub fn attach(_hwnd: isize) -> Result<DesktopAttachment, String> {
        Err("桌面壁纸层只支持 Windows".into())
    }
    pub fn detach(_a: &DesktopAttachment) {}
    pub fn spawn_keepalive(_hwnd: isize) {}
    pub fn refresh_desktop_wallpaper() {}
}

#[cfg(not(windows))]
pub use imp_stub::{
    AttachMode, DesktopAttachment, attach, detach, ensure_dpi_awareness, refresh_desktop_wallpaper,
    spawn_keepalive,
};
