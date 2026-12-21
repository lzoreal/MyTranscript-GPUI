//! 模型管理页的状态动作：清单扫描缓存、下载/取消、使用、目录、删除、导入。
//! 网络下载只在后台线程里跑，通过 `AppEvent::Model` 回传进度/终态。

use crate::app::*;
use crate::events::DlMsg;
use crate::models::{self, ModelView};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

impl AppState {
    pub(crate) fn models_refresh(&mut self) {
        let cards = models::list();
        let free = models::free_bytes();
        let st = self.rt.models_mut();
        st.cards = cards;
        st.free = free;
        st.loaded = true;
    }

    pub(crate) fn models_ensure(&mut self) {
        if !self.rt.models().loaded {
            self.models_refresh();
        }
    }

    pub(crate) fn model_streaming_active(&self) -> String {
        let cur = self.prefs.asr_model().as_str();
        if self
            .rt
            .models()
            .cards
            .iter()
            .any(|m| m.id == cur && m.kind != "whisper")
        {
            cur.to_string()
        } else {
            "en-mini".to_string()
        }
    }

    pub(crate) fn model_offline_active(&self) -> String {
        let cur = self.prefs.asr_model().as_str();
        if self
            .rt
            .models()
            .cards
            .iter()
            .any(|m| m.id == cur && m.kind == "whisper")
        {
            cur.to_string()
        } else {
            "whisper-base-en".to_string()
        }
    }

    pub(crate) fn model_is_active(&self, m: &ModelView) -> bool {
        if m.kind == "whisper" {
            m.id == self.model_offline_active()
        } else {
            m.id == self.model_streaming_active()
        }
    }

    /// 当前是否有识别任务正占着该模型（真壳 `model.in_use`）：离线档看整集/本地/视频转写，流式档看实时识别。
    pub(crate) fn model_in_use(&self, m: &ModelView) -> bool {
        if m.kind == "whisper" {
            self.busy(crate::events::Task::Asr)
                || self.busy(crate::events::Task::LocalAsr)
                || self.busy(crate::events::Task::VidAsr)
        } else {
            self.rt.live_on()
        }
    }

    pub(crate) fn model_name(&self, id: &str) -> String {
        self.rt
            .models()
            .cards
            .iter()
            .find(|m| m.id == id)
            .map(|m| m.name.clone())
            .or_else(|| models::spec(id).map(|s| s.name.to_string()))
            .unwrap_or_else(|| id.to_string())
    }

    /// 「使用 / 下载并使用」
    pub(crate) fn model_use(&mut self, id: &str, cx: &mut Context<Self>) {
        let Some(card) = self.rt.models().cards.iter().find(|m| m.id == id).cloned() else {
            self.toast("找不到这个模型。", cx);
            return;
        };
        if !card.installed {
            self.model_download(id, true, cx);
            return;
        }
        *self.prefs.asr_model_mut() = id.to_string();
        self.save();
        let name = card.name.clone();
        if card.kind == "whisper" {
            self.toast(format!("整集预转写已切换到「{name}」。"), cx);
        } else {
            self.toast(format!("已切换到「{name}」，下次开启实时识别生效。"), cx);
        }
    }

    /// 下载（`then_use=false`）或下载并使用（`then_use=true`）。
    pub(crate) fn model_download(&mut self, id: &str, then_use: bool, cx: &mut Context<Self>) {
        let Some(spec) = models::spec(id) else {
            self.toast("这个模型不是内置模型，无法从上游下载。", cx);
            return;
        };
        if self.busy(crate::events::Task::Model) {
            self.toast("已经在下载模型，等它下完或先取消。", cx);
            return;
        }
        if let Some(free) = self.rt.models().free
            && free < spec.bytes_hint + 20 * 1024 * 1024
        {
            self.toast(
                format!(
                    "存储空间不够：下载「{}」约需 {}，当前剩余 {}。",
                    spec.name,
                    models::fmt_bytes(spec.bytes_hint),
                    models::fmt_bytes(free)
                ),
                cx,
            );
            return;
        }
        let cancel = Arc::new(AtomicBool::new(false));
        let st = self.rt.models_mut();
        st.dl = Some((id.to_string(), 0, spec.bytes_hint));
        st.cancel = Some((id.to_string(), cancel.clone()));
        st.pending_pick = then_use.then(|| id.to_string());
        let tx = self.rt.bus().sender();
        let spec_id = spec.id.to_string();
        let cancel2 = cancel.clone();
        let ok = crate::task::spawn("model-download", move || {
            let res = models::download(&spec_id, cancel2, tx.clone());
            let msg = match res {
                Ok(n) => DlMsg::Done(n),
                Err(e) => DlMsg::Err(e),
            };
            let _ = tx.send(crate::events::AppEvent::Model { id: spec_id, msg });
        });
        if !ok {
            let st = self.rt.models_mut();
            st.dl = None;
            st.cancel = None;
            st.pending_pick = None;
            self.toast("起后台下载线程失败，请重试", cx);
            return;
        }
        self.claim(crate::events::Task::Model);
        let name = spec.name;
        self.toast(format!("开始下载「{name}」模型…"), cx);
    }

    pub(crate) fn model_cancel(&mut self, id: &str, cx: &mut Context<Self>) {
        if let Some((cur, flag)) = self.rt.models().cancel.clone()
            && cur == id
        {
            flag.store(true, Ordering::SeqCst);
            self.toast("正在取消下载…", cx);
        }
    }

    pub(crate) fn model_open_dir(&mut self, id: &str, cx: &mut Context<Self>) {
        let dir = models::root().join(id);
        if !dir.is_dir() {
            self.toast(format!("模型目录不存在：{}", dir.display()), cx);
            return;
        }
        let _ = std::process::Command::new("explorer").arg(&dir).spawn();
    }

    pub(crate) fn model_remove(&mut self, id: &str, cx: &mut Context<Self>) {
        let streaming = self.model_streaming_active();
        let offline = self.model_offline_active();
        if id == streaming || id == offline {
            self.toast("这是正在使用的模型，先切到别的模型再删。", cx);
            return;
        }
        if let Some(card) = self.rt.models().cards.iter().find(|m| m.id == id).cloned()
            && self.model_in_use(&card)
        {
            self.toast("有任务正用着这个模型，等它跑完再删。", cx);
            return;
        }
        if self.busy(crate::events::Task::Model)
            && self
                .rt
                .models()
                .dl
                .as_ref()
                .map(|(cur, _, _)| cur == id)
                .unwrap_or(false)
        {
            self.toast("这个模型正在下载，先取消再删。", cx);
            return;
        }
        let name = self.model_name(id);
        match models::remove_dir(id) {
            Ok(()) => {
                crate::log_info!("model", "删除模型 {id}");
                self.models_refresh();
                self.toast("已删除模型。", cx);
                let _ = name;
            }
            Err(e) => self.toast(format!("删除失败：{e}"), cx),
        }
    }

    pub(crate) fn model_import(&mut self, cx: &mut Context<Self>) {
        let Some(src) = crate::settings::pick_dir("选择 sherpa-onnx 模型文件夹") else {
            return;
        };
        match models::import_dir(&src) {
            Ok((id, name)) => {
                crate::log_info!("model", "导入模型 {name} -> {id}");
                self.models_refresh();
                *self.prefs.asr_model_mut() = id;
                self.save();
                self.toast(format!("已导入模型：{name}"), cx);
            }
            Err(e) => self.toast(format!("导入失败：{e}"), cx),
        }
    }

    /// `AppEvent::Model` 分发（进度 / 取消 / 完成 / 失败）。
    pub(crate) fn model_msg(&mut self, id: String, msg: DlMsg, cx: &mut Context<Self>) -> bool {
        if let DlMsg::Progress(got, total) = msg {
            if let Some((cur, _, _)) = self.rt.models().dl.as_ref()
                && cur == &id
            {
                self.rt.models_mut().dl = Some((id, got, total));
            }
            return true;
        }
        self.done(crate::events::Task::Model);
        let pick = self.rt.models().pending_pick.clone().filter(|p| p == &id);
        {
            let st = self.rt.models_mut();
            st.dl = None;
            st.cancel = None;
            st.pending_pick = None;
        }
        self.models_refresh();
        let name = self.model_name(&id);
        match msg {
            DlMsg::Done(_) => {
                if pick.is_some() {
                    *self.prefs.asr_model_mut() = id.clone();
                    self.save();
                }
                self.toast(format!("模型已就绪：{name}"), cx);
            }
            DlMsg::Err(e) if e.contains("取消") => {
                self.toast("已取消下载，进度保留，下次可续传。", cx);
            }
            DlMsg::Err(e) => {
                self.toast(format!("模型下载失败：{e}"), cx);
            }
            DlMsg::Progress(..) => {}
        }
        true
    }
}
