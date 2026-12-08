# NOTICE · 来源与许可

QyraAI 是以两个开源项目为基础合并重构的衍生作品，**整体以 AGPL-3.0 发布**（见 `LICENSE`）。

| 上游 | 本仓库中的位置 | 许可 | 用到了什么 |
|---|---|---|---|
| [dsh-Go](https://github.com/ccch1mneyyy/dsh-go) | `flutter/lib`、`flutter/assets`、`flutter/shaders`、`packages/` | AGPL-3.0 | Flutter UI 代码与设计系统引擎（`AppMotion` / `GlassSurface` / `AppShape` / `AppType`）、`dsh_client` / `dsh_remote` / `dsh_tavern` / `dartssh2` 四个 path 包 |
| [AiCode / 13-Qyaill](https://github.com/jieapi/aicode) | 尚未并入（仅作方案勘察） | GPL-3.0 | 容器 / 终端 / SSH 的能力设计；代码将在后续里程碑迁入 |

## 许可兼容性

GPL-3.0 与 AGPL-3.0 可单向合并：GPL-3.0 代码并入 AGPL-3.0 作品是允许的，反向不行。
因此本仓库整体按 **AGPL-3.0** 授权；分发（含网络服务）时必须保留本文件与 `LICENSE`，并提供对应源码。

## 未使用的内容

- 未使用 dsh-Go 的插件体系（`sdk/plugin-kit`、`examples/plugins`、`market/`、`/dsh-go/v1/*` 桥）；
- 未使用其网页版（`site/`、`docs-site/`、`app/assets/web`）的布局与样式；
- 未复用其品牌名、吉祥物与成品图片：品牌标识、应用图标、空状态插画均为本仓库代码绘制（见 `开发文档/UI设计规范.md` §九）。
