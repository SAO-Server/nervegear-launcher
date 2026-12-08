# NerveGear 启动器

NerveGear 启动器是《刀剑神域：誓约（SAO OATH）》整合包的启动器与更新客户端，对应 Minecraft 1.20.1 与 NeoForge 47.1.106 环境。项目基于 [HMCL](https://github.com/HMCL-dev/HMCL) v3.17.0.361 开发，保留上游署名并使用独立的数据目录。

本仓库维护启动器源码与构建配置。

## 核心能力

- 负责 OATH 整合包的安装与更新
- 负责 ARGUS ID 登录与游戏启动交接

## 源码构建

构建需要包含 JavaFX 的 Java 17 环境（例如 Liberica JDK 17 `jdk+fx`），运行前需确认 Java 17 已在 `PATH` 中。在 Linux 环境下执行构建还需要安装 Xvfb。

在 Windows 的 PowerShell 中进入仓库根目录，运行以下命令。

```powershell
.\gradlew.bat build
```

在 Linux 上进入仓库根目录，运行以下命令。

```bash
xvfb-run --auto-servernum ./gradlew build --no-daemon
```

构建完成后，编译产物输出在 `HMCL/build/libs/` 目录，供本地调试或后续发行流程使用。

## 跨仓协作

- `SAO-Server/sao-auth` 维护 ARGUS ID 账号服务与专服准入（私有仓库）
- `SAO-Server/sao-pack-oath` 维护 OATH 整合包内容
- `SAO-Server/release-pipelines` 负责构建产物与发行流程的交接

## 仓库文档

- 项目规划与更新机制见 [SAO-PLAN.md](SAO-PLAN.md) 和 [SAO-UPDATES.md](SAO-UPDATES.md)
- 社交协议、社交服务与好友相关文档见 [SOCIAL-PROTOCOL.md](SOCIAL-PROTOCOL.md)、[SOCIAL-SERVICE.md](SOCIAL-SERVICE.md) 和 [SAO-FRIENDS.md](SAO-FRIENDS.md)
- 正版外观继承说明见 [INHERITED-TEXTURES.md](INHERITED-TEXTURES.md)

## 许可协议

本仓库基于 GNU GPL v3 开源，完整条款见 [LICENSE](LICENSE)，同时保留上游 HMCL 项目的版权与署名声明。
