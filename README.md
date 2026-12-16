# SFV

<img src="./shared/src/commonMain/composeResources/drawable/sfv.svg" alt="logo" align="right" width="135">

**Super Frame Vision**

![Linux](https://img.shields.io/badge/Linux-FCC624?style=&logo=linux&logoColor=black)
![Win](https://img.shields.io/badge/Windows-10/11-2376bc?style=flat&logo=windows&logoColor=ffffff)
![macOS](https://img.shields.io/badge/MacOS-333?style=flat&logo=apple&logoColor=ffffff)

![License](https://img.shields.io/github/license/sor2171/Super_Frame_Vision.svg)
![KMP](https://img.shields.io/badge/Kotlin_Multiplatform-7F52FF?style=flat&logo=kotlin&logoColor=white)

zh | [en](./README_en.md)

---

这是一个 Kotlin 多平台项目，目标平台为桌面端（JVM）。

本项目的目的是提供一个多平台的，基于 
[`FFmpeg Kit KMP`](https://github.com/SOR2171/FFmpeg-Kit_KMP) (GPL-3.0)
和 [`NCNN`](https://github.com/Tencent/ncnn) 的超分插帧方案。并尽可能地提供更多的选项与好看易读的 UI。

内含一种封装 NCNN 库，并实现模型加载，分 tile 推理，协程运行的方案。

## 主要功能

- **多模式 AI 处理**：支持图片超分辨率（Image SR）、视频超分辨率（Video SR）、视频插帧（Video FI，支持转场检测防鬼影）以及视频超分+插帧（Video SR&FI）。
- **帧序列文件夹处理**：通过主页「选择文件夹」导入图片帧序列（兼容 PNG、JPG/JPEG、WEBP、BMP、TIFF 等常见格式，按文件名自然排序），支持超分、插帧及超分+插帧处理，并在原帧序列目录下自动创建防重名的 `output` 文件夹（已存在时自动递增为 `output_1`、`output_2` 等）输出处理后的图像序列。
- **灵活队列与批量导入**：支持多选文件、拖拽导入文件或拖入文件夹批量导入视频/媒体文件；队列内每个条目独立展示处理方法，长文件名自动省略末尾以保留类型标签，支持点击列表项上的工作类型后在顶部工具栏一键修改。
- **断点续传与实时监控**：自动记录任务指纹（文件头尾哈希 / 帧序列目录内容指纹）以复用未完成缓存；提供实时任务进度、剩余时间估算、控制台日志查看与导出。
- **丰富的可配置项**：支持自定义工作缓存目录、超分/插帧线程数、Vulkan GPU / CPU 计算设备、导出视频容器/编码器/画质档位、自定义输出目录与 Material You 动态主题色。

## 支持的平台

|         | X64 | Arm64 |
|---------|:---:|:-----:|
| Windows | ✅  |       |
| Linux   | ✅  |       |
| MacOS   |     |  ✅   |

## 关于 AI 模型

我使用了如下 ONNX 模型生成 NCNN 模型：

[RIFE](https://huggingface.co/SOR2171/RIFE-ONNX/tree/main)

[RealESRGAN](https://huggingface.co/SceneWorks/real-esrgan-onnx/tree/main)

[RealESRGAN_x4plus_anime](https://huggingface.co/mhmtaufiq/realesrgan-onnx/tree/main)
（还没用上）

参数均为 `inputshape=[1,6,1024,1024],[1,1,1,1]`，且使用 `ncnnoptimize` 进行16位量化。

### 运行应用

使用 IDE 工具栏中运行控件提供的运行配置。你也可以使用以下命令和选项：

- 热重载：`./gradlew :desktopApp:hotRun --auto`
- 标准运行：`./gradlew :desktopApp:run`

了解更多关于 [Kotlin 多平台](https://www.jetbrains.com.cn/en-us/help/kotlin-multiplatform-dev/get-started.html)…

## 开源协议与 FFmpeg 声明

本项目使用了 [FFmpeg](https://ffmpeg.org/)（通过 [`FFmpeg Kit KMP`](https://github.com/SOR2171/FFmpeg-Kit_KMP)），并启用了在 GPL 协议下编译的相关组件。

因此，本项目遵循 **[GNU General Public License v3.0 (GPL-3.0)](./LICENSE)** 开放源代码。

- FFmpeg 的版权归属于其原始开发者及 FFmpeg 项目团队。
- 有关 FFmpeg 的更多许可协议说明与源代码，请参阅 [FFmpeg 官方网站](https://ffmpeg.org/) 与 [FFmpeg 法律合规声明](https://ffmpeg.org/legal.html)。

## 项目结构说明

更多关于模块设计、Composable UI 层次结构、核心领域服务（ProcessLauncher、MediaProcessor、NcnnRunner、
FFmpegRunner）以及构建/测试命令的详细规范，可参阅 **[AGENTS.md](./AGENTS.md)** 快速了解项目全貌。
