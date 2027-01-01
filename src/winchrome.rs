//! Windows 窗口外框：标题栏与 1px 描边默认跟随系统外观，
//! 系统是浅色时深色 App 顶上就挂一条白带（用户反馈「顶部有白色边框」）。
//! 这里按 App 当前调色板把标题栏 / 描边染成同色，并去掉 DWM 那圈描边。

#[cfg(windows)]
mod imp {
    use std::sync::atomic::{AtomicIsize, Ordering};
    use windows_sys::Win32::Foundation::{BOOL, HWND, LPARAM, RECT};
    use windows_sys::Win32::Graphics::Dwm::{
        DWMWA_BORDER_COLOR, DWMWA_CAPTION_COLOR, DWMWA_TEXT_COLOR, DWMWA_USE_IMMERSIVE_DARK_MODE,
        DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_DONOTROUND, DwmSetWindowAttribute,
    };
    use windows_sys::Win32::System::Threading::GetCurrentProcessId;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        EnumWindows, GWL_STYLE, GetClientRect, GetForegroundWindow, GetWindowLongW, GetWindowRect,
        GetWindowThreadProcessId, IsWindow, IsWindowVisible, SWP_FRAMECHANGED, SWP_NOACTIVATE,
        SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, SetWindowLongW, SetWindowPos,
    };

    /// 主窗 HWND（在主窗创建回调里锁存）。悬浮迷你窗/字幕窗同进程且先枚举到，
    /// 不能靠「第一个可见顶层窗口」猜主窗，否则去边框/DWM 染色会打到浮窗上。
    static MAIN_WINDOW: AtomicIsize = AtomicIsize::new(0);

    pub fn set_main_window(hwnd: isize) {
        MAIN_WINDOW.store(hwnd, Ordering::Relaxed);
    }

    /// `DWMWA_COLOR_NONE`：让 DWM 不画那圈 1px 描边。
    const COLOR_NONE: u32 = 0xFFFF_FFFF;

    struct Found(HWND);

    /// # Safety
    ///
    /// 只能当 `EnumWindows` 的回调用：`lparam` 必须是 `own_window()` 传进来的
    /// `&mut Found`，且那个引用在 `EnumWindows` 返回前一直有效（系统是同步回调）。
    unsafe extern "system" fn cb(hwnd: HWND, lparam: LPARAM) -> BOOL {
        // SAFETY: 见函数文档——lparam 是 own_window() 里 &mut found 的地址，调用期间活着且独占。
        let out = unsafe { &mut *(lparam as *mut Found) };
        let mut pid = 0u32;
        // SAFETY: hwnd 由系统枚举给出（可能是别的进程的窗口，但一定是个句柄值）；
        // pid 是栈上局部变量，写入范围就是它自己。
        unsafe { GetWindowThreadProcessId(hwnd, &mut pid) };
        // SAFETY: 两个 API 对任意句柄值都安全——无效句柄只会返回 0 / 空，不会解引用。
        if pid == unsafe { GetCurrentProcessId() } && unsafe { IsWindowVisible(hwnd) } != 0 {
            out.0 = hwnd;
            return 0; // 停
        }
        1
    }

    fn own_window() -> Option<HWND> {
        let latched = MAIN_WINDOW.load(Ordering::Relaxed);
        if latched != 0 {
            let hwnd = latched as HWND;
            // SAFETY: 只查询锁存句柄是否仍有效（窗口可能已经销毁，IsWindow 不访问用户内存）。
            if unsafe { IsWindow(hwnd) } != 0 {
                return Some(hwnd);
            }
        }
        let mut found = Found(std::ptr::null_mut());
        // SAFETY: 回调与 &mut found 都是活到本次调用返回的栈数据；EnumWindows 同步遍历、
        // 不保存回调指针，返回后 found 的所有权回到这里。
        unsafe {
            EnumWindows(Some(cb), &mut found as *mut _ as LPARAM);
        }
        if found.0.is_null() {
            None
        } else {
            Some(found.0)
        }
    }

    fn colorref(rgb: (u8, u8, u8)) -> u32 {
        (rgb.0 as u32) | ((rgb.1 as u32) << 8) | ((rgb.2 as u32) << 16)
    }

    /// 无边框：gpui 建窗时带 WS_CAPTION，NCCALCSIZE 会留出 7px 左右/上下透明框，
    /// 屏幕上看就是 App 四周一圈「边」。这里直接摘掉 CAPTION/THICKFRAME 再触发一次
    /// FRAMECHANGED，把客户区拉满窗口矩形——窗口矩形 = 内容矩形，四周贴边。
    fn strip_frame(hwnd: HWND) {
        const WS_CAPTION_BIT: i32 = 0x00C0_0000;
        const WS_THICK_BIT: i32 = 0x0004_0000;
        // SAFETY: hwnd 来自 own_window()（本进程的窗口）；RECT 全字段初始化，API 只写这块栈内存。
        // 调用方保证在**创建窗口的那个线程**上调这个函数（SetWindowLongW 的约束）。
        unsafe {
            let mut c = RECT {
                left: 0,
                top: 0,
                right: 0,
                bottom: 0,
            };
            if GetClientRect(hwnd, &mut c) == 0 {
                return;
            }
            let (cw, ch) = (c.right - c.left, c.bottom - c.top);
            let style = GetWindowLongW(hwnd, GWL_STYLE);
            if style & WS_CAPTION_BIT != 0 || style & WS_THICK_BIT != 0 {
                SetWindowLongW(hwnd, GWL_STYLE, style & !(WS_CAPTION_BIT | WS_THICK_BIT));
                SetWindowPos(
                    hwnd,
                    std::ptr::null_mut(),
                    0,
                    0,
                    cw,
                    ch,
                    SWP_FRAMECHANGED | SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE,
                );
            }
        }
    }

    /// 去掉了系统标题栏的后果：没有 HTCAPTION 区域，拖不动窗。
    /// 不能用 `WM_NCLBUTTONDOWN/HTCAPTION`——那会就地进入系统的模态移动循环，
    /// 把我们自己（正在处理 gpui 事件）重入进去，实测直接崩溃退进程。
    /// 改成在独立线程里跟踪左键 + 光标，把窗口跟着光标平移，全程不阻塞 UI 线程。
    pub fn begin_drag() {
        use windows_sys::Win32::Foundation::POINT;
        use windows_sys::Win32::UI::Input::KeyboardAndMouse::{GetAsyncKeyState, VK_LBUTTON};
        use windows_sys::Win32::UI::WindowsAndMessaging::GetCursorPos;
        // SAFETY: 这里只取一个句柄，不持有引用——窗口随时可能被销毁，
        // 所以线程里每次调用都按「失败就收工」处理（返回值判 0），不会对失效句柄解引用。
        unsafe {
            let hwnd = GetForegroundWindow();
            if hwnd.is_null() {
                return;
            }
            let raw = hwnd as isize; // HWND 是裸指针，跨线程只能带整数
            crate::task::spawn("win-drag", move || {
                let hwnd = raw as HWND;
                let mut pt = POINT { x: 0, y: 0 };
                if GetCursorPos(&mut pt) == 0 {
                    return;
                }
                let mut rc = RECT {
                    left: 0,
                    top: 0,
                    right: 0,
                    bottom: 0,
                };
                if GetWindowRect(hwnd, &mut rc) == 0 {
                    return;
                }
                let (sx, sy) = (pt.x, pt.y);
                let (wx, wy) = (rc.left, rc.top);
                loop {
                    // 左键抬起（高字节为 0）就收工
                    if (GetAsyncKeyState(VK_LBUTTON as i32) as u16) & 0x8000 == 0 {
                        break;
                    }
                    GetCursorPos(&mut pt);
                    // 先按一次 4px 阈值再动窗，点一下不抖
                    if (pt.x - sx).abs() + (pt.y - sy).abs() >= 4 {
                        SetWindowPos(
                            hwnd,
                            std::ptr::null_mut(),
                            wx + (pt.x - sx),
                            wy + (pt.y - sy),
                            0,
                            0,
                            SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE,
                        );
                    }
                    std::thread::sleep(std::time::Duration::from_millis(4));
                }
            });
        }
    }

    /// 按 App 背景色重染标题栏。调用方（app/render.rs 的 rt.chrome_for）已做同色去重；
    /// 首帧窗口还没建好就先跳过。
    pub fn apply(bg: (u8, u8, u8), ink: (u8, u8, u8)) {
        let Some(hwnd) = own_window() else { return };
        strip_frame(hwnd);
        let dark: BOOL = 1;
        let cap = colorref(bg);
        let text = colorref(ink);
        let border = COLOR_NONE;
        // SAFETY: 每个属性值的指针都指向本作用域内活着的 BOOL/u32，长度按 size_of 传；
        // 调用是同步的，返回前这些值不会失效。失败（老系统不认属性）只返回错误码，忽略即可。
        unsafe {
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_USE_IMMERSIVE_DARK_MODE as u32,
                &dark as *const _ as *const _,
                std::mem::size_of::<BOOL>() as u32,
            );
            // Win11 22000+；更早的系统会返回错误码，忽略即可
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_CAPTION_COLOR as u32,
                &cap as *const _ as *const _,
                std::mem::size_of::<u32>() as u32,
            );
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_TEXT_COLOR as u32,
                &text as *const _ as *const _,
                std::mem::size_of::<u32>() as u32,
            );
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_BORDER_COLOR as u32,
                &border as *const _ as *const _,
                std::mem::size_of::<u32>() as u32,
            );
            // 无边框：Win11 默认给窗口加 8px 圆角 + 一圈外描边，这里要求直角，
            // 让 App 自己的直角贴边（DWM_WINDOW_CORNER_PREFERENCE，仅 22000+ 有效）。
            let corner: i32 = DWMWCP_DONOTROUND;
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_WINDOW_CORNER_PREFERENCE as u32,
                &corner as *const _ as *const _,
                std::mem::size_of::<i32>() as u32,
            );
        }
    }
}

#[cfg(windows)]
pub use imp::{apply, begin_drag, set_main_window};

#[cfg(not(windows))]
pub fn set_main_window(_hwnd: isize) {}

#[cfg(not(windows))]
pub fn apply(_bg: (u8, u8, u8), _ink: (u8, u8, u8)) {}

#[cfg(not(windows))]
pub fn begin_drag() {}
