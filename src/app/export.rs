//! 设置页本地数据导出：只在 app 状态机层起后台任务，写盘走 `store` IO 边界。

use crate::app::*;
use crate::events::AppEvent;

impl AppState {
    /// 导出本地数据 JSON（后台写盘；页面渲染/回调只调用这个状态机方法）。
    pub fn export_saved_json(&mut self, cx: &mut Context<Self>) {
        self.save();
        let saved = self.rt.saved().clone();
        let dst = crate::store::dir().join("export.json");
        let tx = self.rt.bus().sender();
        let out = dst.clone();
        let ok = crate::task::spawn("export-json", move || {
            let res = crate::store::export_json_to(&saved, &out).map(|()| out);
            let _ = tx.send(AppEvent::DataExport(res));
        });
        if ok {
            self.toast("正在导出 JSON…", cx);
        } else {
            self.toast("起后台导出线程失败，请重试", cx);
        }
    }
}
