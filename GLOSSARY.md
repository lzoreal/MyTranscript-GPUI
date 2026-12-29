# MyTranscript

MyTranscript 是本地优先的音频、播客、有声书与字幕应用。本词汇表约定插件平台相关概念。

## Language

**插件（Plugin）**:
由宿主加载、按清单声明能力并在受限环境中运行的扩展单元。
_Avoid_: 扩展包、模块

**插件清单（Manifest）**:
描述插件身份、版本、入口、能力与权限的声明式文件。
_Avoid_: 配置文件、插件配置

**宿主（Host）**:
加载插件，并通过明确的宿主接口提供能力与数据的 MyTranscript 主程序。
_Avoid_: 容器、壳

**插件运行时（Plugin Runtime）**:
执行插件脚本并管理插件生命周期、资源限制与宿主调用的组件。
_Avoid_: JS 引擎、脚本环境

**插件宿主进程（Plugin Host Process）**:
独立于 UI 进程、承载插件运行时的操作系统进程。
_Avoid_: 沙箱进程、子进程

**原生插件协议（Native Plugin Protocol）**:
MyTranscript 自有、按版本演进的插件接口契约，是插件开发与运行的主协议。
_Avoid_: 主协议、内部协议、私有协议

**音源插件（Audio Source Plugin）**:
提供音乐或有声书的搜索、详情、音轨与播放地址能力的插件。
_Avoid_: 音乐源、有声书源、在线源

**声明式音源（Declarative Audio Source）**:
只通过 JSON 声明请求模板与字段映射、不执行脚本的音源插件。
_Avoid_: JSON 音源、静态音源

**兼容适配器（Compatibility Adapter）**:
把外部插件协议（如洛雪、MusicFree）翻译为原生插件协议的中间层。
_Avoid_: 兼容层、转换器、桥接

**通用插件平台**:
除音源外，还允许插件通过受控扩展点提供命令、后台任务、设置或界面等能力的插件体系。
_Avoid_: 插件系统、插件框架

**插件 UI（Plugin UI）**:
插件用 JS 声明的宿主原生组件树，由宿主分别以 GPUI 和 Compose 渲染；不是插件自带的 HTML 或原生视图模块。
_Avoid_: 原生 UI 插件、插件页面

**宿主插槽（Host Slot）**:
宿主在页面中声明的受控挂载点，插件 UI 可以在其中挂载一个组件子树。
_Avoid_: 页面注入点、挂载点

**宿主浮层（Host Overlay）**:
宿主管理的全局浮层区域，插件可以在其中挂载带明确归属和关闭入口的插件 UI；权限确认、系统栏与安全区域始终由宿主保护。
_Avoid_: 全局弹窗、悬浮层

**插件凭据库（Plugin Credential Store）**:
宿主按插件命名空间隔离并加密保存 Cookie 与密钥的存储；插件不能读取主程序账号、系统凭据或其他插件的凭据。
_Avoid_: Cookie 存储、密钥表

**插件存储（Plugin Storage）**:
宿主按插件命名空间隔离的结构化持久化存储，由插件声明 schema 版本并通过迁移钩子升级。
_Avoid_: 插件数据库、本地缓存