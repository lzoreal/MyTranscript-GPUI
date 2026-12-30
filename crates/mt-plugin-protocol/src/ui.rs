//! 宿主渲染的插件 UI 组件树：结构、样式限制与规模校验。

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

pub const MAX_UI_DEPTH: usize = 16;
pub const MAX_UI_NODES: usize = 300;
pub const MAX_UI_STRING_CHARS: usize = 4000;

/// 宿主公布的插槽名。插件只能在清单 `ui.slots` 中声明这些挂载点。
pub const HOST_SLOTS: &[&str] = &[
    "settings.plugins",
    "player.footer",
    "library.header",
    "discover.banner",
];

pub fn is_known_slot(name: &str) -> bool {
    HOST_SLOTS.contains(&name)
}

/// 校验插件声明的全局浮层标识：小写字母、数字、点、横线或下划线，1–40 个字符。
pub fn valid_overlay_name(name: &str) -> bool {
    let len = name.len();
    (1..=40).contains(&len)
        && name
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || matches!(c, '.' | '-' | '_'))
}

/// 清单 `ui` 段：声明要挂载的宿主插槽与全局浮层。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginUiSpec {
    #[serde(default)]
    pub slots: Vec<String>,
    #[serde(default)]
    pub overlays: Vec<String>,
}

/// 宿主组件目录。插件只能使用这些语义组件，不能自带 HTML / 原生视图。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum UiComponent {
    Page,
    Section,
    Row,
    Stack,
    Text,
    Button,
    IconButton,
    TextField,
    Switch,
    Slider,
    Select,
    List,
    ListItem,
    Image,
    Badge,
    Progress,
    Spacer,
}

impl UiComponent {
    pub const ALL: &'static [UiComponent] = &[
        UiComponent::Page,
        UiComponent::Section,
        UiComponent::Row,
        UiComponent::Stack,
        UiComponent::Text,
        UiComponent::Button,
        UiComponent::IconButton,
        UiComponent::TextField,
        UiComponent::Switch,
        UiComponent::Slider,
        UiComponent::Select,
        UiComponent::List,
        UiComponent::ListItem,
        UiComponent::Image,
        UiComponent::Badge,
        UiComponent::Progress,
        UiComponent::Spacer,
    ];

    pub const fn as_str(self) -> &'static str {
        match self {
            UiComponent::Page => "page",
            UiComponent::Section => "section",
            UiComponent::Row => "row",
            UiComponent::Stack => "stack",
            UiComponent::Text => "text",
            UiComponent::Button => "button",
            UiComponent::IconButton => "iconButton",
            UiComponent::TextField => "textField",
            UiComponent::Switch => "switch",
            UiComponent::Slider => "slider",
            UiComponent::Select => "select",
            UiComponent::List => "list",
            UiComponent::ListItem => "listItem",
            UiComponent::Image => "image",
            UiComponent::Badge => "badge",
            UiComponent::Progress => "progress",
            UiComponent::Spacer => "spacer",
        }
    }
}

/// 插件提交的组件树节点。`props` 只允许语义属性，不允许样式字符串或原始色值。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct UiNode {
    pub component: UiComponent,
    #[serde(default)]
    pub props: Map<String, Value>,
    #[serde(default)]
    pub children: Vec<UiNode>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct UiTreeStats {
    pub node_count: usize,
    pub max_depth: usize,
}

/// 校验组件树；返回节点数与最大深度，供宿主限流 / 日志使用。
pub fn validate_ui_tree(root: &UiNode) -> Result<UiTreeStats, String> {
    let mut stats = UiTreeStats::default();
    visit(root, 1, &mut stats)?;
    Ok(stats)
}

fn visit(node: &UiNode, depth: usize, stats: &mut UiTreeStats) -> Result<(), String> {
    if depth > MAX_UI_DEPTH {
        return Err(format!("插件 UI 组件树超过最大深度 {MAX_UI_DEPTH}"));
    }
    stats.node_count += 1;
    stats.max_depth = stats.max_depth.max(depth);
    if stats.node_count > MAX_UI_NODES {
        return Err(format!("插件 UI 组件树超过最大节点数 {MAX_UI_NODES}"));
    }
    for (key, value) in &node.props {
        if forbidden_prop(key) {
            return Err(format!(
                "插件 UI 不允许使用样式/原始绘制属性：{key}（只能使用宿主语义组件和设计 token）"
            ));
        }
        if let Some(text) = value.as_str()
            && text.chars().count() > MAX_UI_STRING_CHARS
        {
            return Err(format!(
                "插件 UI 属性 {key} 的字符串超过 {MAX_UI_STRING_CHARS} 个字符"
            ));
        }
        if let Some(array) = value.as_array()
            && array.len() > MAX_UI_NODES
        {
            return Err(format!("插件 UI 属性 {key} 的数组过长"));
        }
    }
    for child in &node.children {
        visit(child, depth + 1, stats)?;
    }
    Ok(())
}

fn forbidden_prop(key: &str) -> bool {
    let normalized: String = key
        .chars()
        .filter(|c| !matches!(c, '-' | '_'))
        .flat_map(|c| c.to_lowercase())
        .collect();
    matches!(
        normalized.as_str(),
        "style"
            | "css"
            | "class"
            | "classname"
            | "color"
            | "background"
            | "backgroundcolor"
            | "font"
            | "fontfamily"
            | "fontsize"
            | "fontweight"
            | "lineheight"
            | "border"
            | "borderradius"
            | "margin"
            | "padding"
            | "position"
            | "transform"
            | "width"
            | "height"
            | "rawhtml"
            | "dom"
            | "canvas"
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn leaf(component: UiComponent, props: Value) -> UiNode {
        UiNode {
            component,
            props: props.as_object().cloned().unwrap_or_default(),
            children: Vec::new(),
        }
    }

    #[test]
    fn valid_tree_reports_stats() {
        let root = UiNode {
            component: UiComponent::Page,
            props: Map::new(),
            children: vec![UiNode {
                component: UiComponent::Section,
                props: Map::new(),
                children: vec![
                    leaf(UiComponent::Text, json!({"text":"hello"})),
                    leaf(
                        UiComponent::Button,
                        json!({"label":"播放","variant":"primary"}),
                    ),
                ],
            }],
        };
        let stats = validate_ui_tree(&root).unwrap();
        assert_eq!(stats.node_count, 4);
        assert_eq!(stats.max_depth, 3);
    }

    #[test]
    fn raw_style_props_are_rejected() {
        let node = leaf(UiComponent::Text, json!({"text":"hello","color":"#ff0000"}));
        assert!(validate_ui_tree(&node).is_err());
        let node = leaf(UiComponent::Stack, json!({"style":"display:flex"}));
        assert!(validate_ui_tree(&node).is_err());
        let node = leaf(UiComponent::Stack, json!({"font-size":"18px"}));
        assert!(validate_ui_tree(&node).is_err());
    }

    #[test]
    fn depth_and_node_limits_are_enforced() {
        let mut node = leaf(UiComponent::Text, json!({"text":"x"}));
        for _ in 0..MAX_UI_DEPTH {
            node = UiNode {
                component: UiComponent::Stack,
                props: Map::new(),
                children: vec![node],
            };
        }
        assert!(validate_ui_tree(&node).is_err());

        let root = UiNode {
            component: UiComponent::Row,
            props: Map::new(),
            children: (0..MAX_UI_NODES)
                .map(|_| leaf(UiComponent::Spacer, json!({})))
                .collect(),
        };
        assert!(validate_ui_tree(&root).is_err());
    }

    #[test]
    fn component_names_round_trip() {
        for component in UiComponent::ALL {
            let json = serde_json::to_string(component).unwrap();
            assert_eq!(json, format!("\"{}\"", component.as_str()));
            assert_eq!(
                serde_json::from_str::<UiComponent>(&json).unwrap(),
                *component
            );
        }
    }
}
