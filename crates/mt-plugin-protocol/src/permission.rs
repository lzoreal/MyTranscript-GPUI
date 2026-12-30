//! 插件权限清单。

use serde::{Deserialize, Serialize};
use std::fmt;
use std::str::FromStr;

/// 插件可以申请的能力权限。
///
/// 业务能力域按 read / write 拆分；高危权限由 [`Permission::is_high_risk`] 标记，
/// 主程序在首次启用时应单独展示。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Permission {
    #[serde(rename = "network.http")]
    NetworkHttp,
    #[serde(rename = "storage")]
    Storage,
    #[serde(rename = "credentials")]
    Credentials,
    #[serde(rename = "background")]
    Background,
    #[serde(rename = "audio.music")]
    AudioMusic,
    #[serde(rename = "audio.audiobook")]
    AudioAudiobook,
    #[serde(rename = "library.read")]
    LibraryRead,
    #[serde(rename = "library.write")]
    LibraryWrite,
    #[serde(rename = "transcript.read")]
    TranscriptRead,
    #[serde(rename = "transcript.write")]
    TranscriptWrite,
    #[serde(rename = "player.read")]
    PlayerRead,
    #[serde(rename = "player.control")]
    PlayerControl,
    #[serde(rename = "settings.read")]
    SettingsRead,
    #[serde(rename = "settings.write")]
    SettingsWrite,
    #[serde(rename = "ui.slots")]
    UiSlots,
    #[serde(rename = "ui.overlay")]
    UiOverlay,
    #[serde(rename = "commands")]
    Commands,
    #[serde(rename = "events.subscribe")]
    EventsSubscribe,
    #[serde(rename = "files.userSelected")]
    FilesUserSelected,
    #[serde(rename = "notes.read")]
    NotesRead,
}

impl Permission {
    pub const ALL: &'static [Permission] = &[
        Permission::NetworkHttp,
        Permission::Storage,
        Permission::Credentials,
        Permission::Background,
        Permission::AudioMusic,
        Permission::AudioAudiobook,
        Permission::LibraryRead,
        Permission::LibraryWrite,
        Permission::TranscriptRead,
        Permission::TranscriptWrite,
        Permission::PlayerRead,
        Permission::PlayerControl,
        Permission::SettingsRead,
        Permission::SettingsWrite,
        Permission::UiSlots,
        Permission::UiOverlay,
        Permission::Commands,
        Permission::EventsSubscribe,
        Permission::FilesUserSelected,
        Permission::NotesRead,
    ];

    pub const fn as_str(self) -> &'static str {
        match self {
            Permission::NetworkHttp => "network.http",
            Permission::Storage => "storage",
            Permission::Credentials => "credentials",
            Permission::Background => "background",
            Permission::AudioMusic => "audio.music",
            Permission::AudioAudiobook => "audio.audiobook",
            Permission::LibraryRead => "library.read",
            Permission::LibraryWrite => "library.write",
            Permission::TranscriptRead => "transcript.read",
            Permission::TranscriptWrite => "transcript.write",
            Permission::PlayerRead => "player.read",
            Permission::PlayerControl => "player.control",
            Permission::SettingsRead => "settings.read",
            Permission::SettingsWrite => "settings.write",
            Permission::UiSlots => "ui.slots",
            Permission::UiOverlay => "ui.overlay",
            Permission::Commands => "commands",
            Permission::EventsSubscribe => "events.subscribe",
            Permission::FilesUserSelected => "files.userSelected",
            Permission::NotesRead => "notes.read",
        }
    }

    /// 高危权限：首次启用时单独展示，撤销后立即阻止调用。
    pub const fn is_high_risk(self) -> bool {
        matches!(
            self,
            Permission::Credentials
                | Permission::Background
                | Permission::LibraryWrite
                | Permission::TranscriptWrite
                | Permission::PlayerControl
                | Permission::SettingsWrite
                | Permission::UiOverlay
                | Permission::FilesUserSelected
        )
    }

    pub fn parse(s: &str) -> Result<Permission, String> {
        s.parse()
    }
}

impl fmt::Display for Permission {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl FromStr for Permission {
    type Err = String;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "network.http" => Ok(Permission::NetworkHttp),
            "storage" => Ok(Permission::Storage),
            "credentials" => Ok(Permission::Credentials),
            "background" => Ok(Permission::Background),
            "audio.music" => Ok(Permission::AudioMusic),
            "audio.audiobook" => Ok(Permission::AudioAudiobook),
            "library.read" => Ok(Permission::LibraryRead),
            "library.write" => Ok(Permission::LibraryWrite),
            "transcript.read" => Ok(Permission::TranscriptRead),
            "transcript.write" => Ok(Permission::TranscriptWrite),
            "player.read" => Ok(Permission::PlayerRead),
            "player.control" => Ok(Permission::PlayerControl),
            "settings.read" => Ok(Permission::SettingsRead),
            "settings.write" => Ok(Permission::SettingsWrite),
            "ui.slots" => Ok(Permission::UiSlots),
            "ui.overlay" => Ok(Permission::UiOverlay),
            "commands" => Ok(Permission::Commands),
            "events.subscribe" => Ok(Permission::EventsSubscribe),
            "files.userSelected" => Ok(Permission::FilesUserSelected),
            "notes.read" => Ok(Permission::NotesRead),
            other => Err(format!("未知权限：{other}")),
        }
    }
}

pub fn all_permissions() -> &'static [Permission] {
    Permission::ALL
}

pub fn high_risk_permissions() -> impl Iterator<Item = Permission> {
    Permission::ALL.iter().copied().filter(|p| p.is_high_risk())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn permissions_round_trip() {
        for p in Permission::ALL {
            let text = p.as_str();
            assert_eq!(text.parse::<Permission>().unwrap(), *p);
            let json = serde_json::to_string(p).unwrap();
            assert_eq!(json, format!("\"{text}\""));
            assert_eq!(serde_json::from_str::<Permission>(&json).unwrap(), *p);
        }
    }

    #[test]
    fn high_risk_permissions_are_marked() {
        let high: Vec<_> = high_risk_permissions().collect();
        assert!(high.contains(&Permission::LibraryWrite));
        assert!(high.contains(&Permission::TranscriptWrite));
        assert!(high.contains(&Permission::Credentials));
        assert!(high.contains(&Permission::UiOverlay));
        assert!(high.contains(&Permission::FilesUserSelected));
        assert!(!high.contains(&Permission::LibraryRead));
        assert!(!high.contains(&Permission::Commands));
    }

    #[test]
    fn unknown_permission_is_rejected() {
        assert!("filesystem.raw".parse::<Permission>().is_err());
    }
}
