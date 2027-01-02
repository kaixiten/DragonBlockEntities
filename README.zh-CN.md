# Dragon Block Entities 0.1.1

[English](README.md) · [公开角色表](models/resources/assets/dragonblockentities/selected.tsv) · [气功渲染说明](docs/KI-RENDERING.md)

Dragon Block Entities（DBE）是 **Minecraft Forge 1.7.10** 的 Dragon Block C 附属模组。公开版有 100 个角色、291 套造型，其中 30 个角色可以随剧情推进招募为伙伴。

## 玩法

打开 DBC 角色界面，点击「图鉴」浏览角色，用方向键切换时期和造型。选择「招募」可以查看加入条件。按住 Shift 点击「图鉴」可管理最多 4 名伙伴，也可以在控制设置里绑定「角色图鉴」快捷键。

NPC 能进行地面战和空战，会格挡、反击、投掷、追击和蓄气。部分角色可以打出十一击连招并在收尾击飞对手。各次出手使用公开动画库里的连续拳脚，反击能量条跟随 DBC 状态栏布局。

有命令权限时，可以用 `/dbesummon broly` 召唤单个对手，用 `/dbesquad raid goku_ssj piccolo` 创建敌方小队。输入 `/dbesquad status raid` 查看队伍，输入 `/dbesquad dismiss raid` 解散队伍。服务端控制台的召唤位置在世界出生点附近。

## 安装

| 模组 | 客户端 | 独立服务端 |
| --- | --- | --- |
| Dragon Block Entities 0.1.1 | 必装 | 必装 |
| JRMCore 1.3.51 | 必装 | 必装 |
| Dragon Block C 1.4.85 | 必装 | 必装 |
| JBRA Client 1.6.52 | 必装 | 无需安装 |
| CustomNPC+ 1.11.1 | 可选 | 可选 |
| UniMixins 0.3.1 | 可选 | 可选 |

CustomNPC+ 可让自定义 NPC 使用 DBE 的模型、动作和战斗 AI。UniMixins 可改善超高血量目标的气感显示和小额伤害结算，并支持 NPC+ 格挡判定。DBE 已内置专用的 GeckoLib 运行库，其他模组需要独立版时请保留。

联机时，两端要使用同一份 DBE。切换版本前请备份存档。公开版沿用公开模型、贴图、动画库和原版音效引用，不含独立玩家战斗模组和角色语音包。角色更多的版本所建的存档可能引用公开版缺少的造型。

## 从源码构建

Gradle 使用 JDK 25，Minecraft 工具链需要 Java 8。首次构建需联网。请按[英文说明](README.md#build)将 5 个依赖文件放入仓库根目录的 `lib/`，两项可选联动在编译时也需要。

在仓库根目录打开 PowerShell，运行 `.\gradlew.bat build`。Linux 或 macOS 使用 `./gradlew build`。安装包为 `build/libs/dragonblockentities-0.1.1.jar`，带 `-dev` 和 `-sources` 的文件仅供开发。

## 许可

原创代码采用 [MIT 许可](LICENSE)。[模型集合](models/README.md)含 Hedaox 的 Ninjin Entities 改编内容，采用 [GPLv3 许可](models/LICENSE)。其余署名和许可范围见 [NOTICE.md](NOTICE.md)。
