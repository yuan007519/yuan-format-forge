# 袁神的格式工坊（Yuan Format Forge）

Android 端的本地文件格式转换工具。内置 FFmpeg 6.0，图片、PDF、PDF 页面、Office 文档、字幕、音频、视频、文本编码转换都在设备上完成，不联网，也不声明任何权限；另外能把手机里装好的 APK 连主包带分片拷出来。

- 包名 `com.fmtlab.toolbox`
- minSdk 24，targetSdk 34
- 构建方式：aapt2 + javac + d8 + apksigner，不使用 Gradle
- 语言：Java（framework API，无 AndroidX）

## 功能

| 模块 | 输入 | 输出 |
|---|---|---|
| 文本乱码修复 | txt / log / md / csv 等文本 | 6 种编码另存 |
| 图片 | png / jpg / jpeg / jfif / webp / bmp / gif / ico / tif / tiff / tga / qoi / ppm / psd | png / jpg / webp / bmp / tiff / tga / qoi / ico / ppm |
| PDF | pdf / 图片 | png / jpg / webp / pptx / txt / md / html / docx（版式）/ pdf |
| PDF 工具箱 | pdf | 提取页、删页、转方向、瘦身后的新 pdf |
| 文档 | docx / xlsx / pptx / odt / ods / odp / epub / html / md / rtf / csv / tsv / json / xml / yaml / txt | txt / md / html / docx / odt / rtf / pdf / epub / csv / tsv / json / xlsx / ods；pptx 另可导出 png / jpg |
| 字幕 | srt / vtt / ass / ssa | srt / vtt / ass / ssa / txt |
| 音频 | aac / flac / m4a / mp3 / ogg / opus / wav / wma | wav / m4a / aac / mp3 / flac / ogg / opus / wma |
| 视频 | mp4 / m4v / m4s / mkv / mov / avi / flv / wmv / webm / ts / mts / m2ts / mst | mp4 / webm / mkv / mov / gif / jpg（抽帧）/ mp3 / m4a / wav / flac / ogg / aac / opus / wma |
| 万能转码 | FFmpeg 可解的常见音视频（可多选排队），以及本地 m3u8（HLS）+ 同目录分片 | 14 种（MP4 H.264/H.265、MKV、MOV、AVI、WMV、FLV、WebM、MP3、M4A、AAC、WAV、FLAC、OGG） |
| 编码工具箱 | 文本 | Base64 / URL / HEX / Unicode 双向转换 |
| 压缩与解压 | 多个文件 / zip | zip；解压保留目录结构，GBK 文件名自动识别 |
| APK 提取 | 已装应用（只列能启动的） | 主包 apk + split 分片 |
| 历史记录 | — | 最近 120 条输出，可再次分享 |

文档转换只处理文字和表格，不保留版式；Word 里的表格按原样读成表格，转 TXT 用制表符分隔、转 Markdown 出真表格、转 HTML 出 `table`。PDF 转 DOCX 是个例外：文字按 PDF 里的坐标摆放，图片和表格也在原位，表格线围起来的区域会重排成 Word 自己的表格，相邻几行并成一段，带 `/Rotate` 的扫描页转正，左右两栏分别成段；导出后文字仍可编辑。扫描件，或者字体缺 Unicode 映射时，会退回每页一张图的图片版。PDF 转 PPTX 同样是逐页图片；PDF 转文本要有文字层，中文 CID 字体读 ToUnicode 表，简单字体读 /Encoding /Differences。

PDF 工具箱管一个文件里的页面：提取页、删页、整份转 90 / 180 / 270 度、瘦身。页码写法跟 PDF 转图片一样，原文件不动，结果另存成 `原名_提取.pdf`、`_删页`、`_转90`、`_瘦身`，重名加 (2)。做法是只重建 Catalog 与 Pages、每页生成干净的新页对象，剩下的对象原样留着；不合并多个 PDF，合 PDF 仍走“图片转 PDF”。瘦身对本来就紧凑的文件可能反而大几百字节，状态行会照实写出来。

APK 提取把已装应用的安装包拷出来：靠 `AndroidManifest` 里的 `<queries>` 查带启动入口的应用，不申请权限，系统服务、输入法这类没入口的不列。分片应用会连 `split_config.arm64_v8a.apk` 这类分片一起导出，装的时候主包和分片都得在。

万能转码可以多选，选中的文件按顺序排队逐个转，第几个失败了后面照常继续，最后给一句「共 N 个，成功几个、失败几个」。输出目录里已经有同名文件时，可选「另存」（自动加 (2)）或「覆盖」（直接换掉同名文件，适合反复试同一段素材）。队列会存在应用私有数据里，转到一半关掉页面或被系统清掉进程，下次进来可以按提示恢复，输出格式和另存 / 覆盖的选择一并带回。

## 界面与说明

每个页面只留一句话说清干什么，细则收在「关于 → 使用说明」：先是三步用完，再按工具分十来段，最后是常见问题（输出在哪、为什么慢、空间要多少、修不好怎么办）。说明页顶部有一排目录，点一下跳到对应那一段，往下滚时目录会跟着亮。正文放在 `res/raw/guide.txt`，改文案不用动 Java。

## 下载

Release 页面提供两个包，功能相同，区别是内置的 FFmpeg 原生库：

| 文件 | 体积 | 说明 |
|---|---|---|
| `yuan-format-forge_1.7_arm64.apk` | 27.7 MB | 只含 arm64-v8a |
| `yuan-format-forge_1.7_full.apk` | 55.2 MB | arm64-v8a + armeabi-v7a |

签名证书（自签名，与历史版本一致，可覆盖升级）：

```
SHA-256 646ee67e50f20131e315efb5d4654733da4f608173c103ae65f694597238f8b4
```

## 构建

需要 JDK 17、Android SDK（`platforms;android-34`、`build-tools;34.0.0`），以及两个 FFmpegKit 依赖：

| 依赖 | 地址 |
|---|---|
| ffmpeg-kit-full-gpl 6.0-2 | `https://mirrors.huaweicloud.com/repository/maven/com/arthenica/ffmpeg-kit-full-gpl/6.0-2/ffmpeg-kit-full-gpl-6.0-2.aar` |
| smart-exception-java 0.2.1 | `https://mirrors.huaweicloud.com/repository/maven/com/arthenica/smart-exception-java/0.2.1/smart-exception-java-0.2.1.jar` |
| smart-exception-common 0.2.1 | `https://mirrors.huaweicloud.com/repository/maven/com/arthenica/smart-exception-common/0.2.1/smart-exception-common-0.2.1.jar` |

两个 smart-exception jar 必须一起进 classpath 与 d8，只带 `smart-exception-java` 会在真机上缺 `PackageLoader`，FFmpegKit 初始化失败。

构建流程：

```
aapt2 compile -> aapt2 link -> javac -> jar -> d8
-> 合并 classes*.dex、lib/<abi>/*.so（so 用 STORED）
-> zipalign -p -f 4 -> apksigner sign -> apksigner verify
```

具体命令见 `tools/build.ps1`，踩坑记录见 `docs/构建说明.md`。

## 目录

```
app/                     Android 工程
  AndroidManifest.xml
  res/                   布局、资源
  src/com/fmtlab/toolbox/
    HomeActivity.java    模块入口
    TextActivity.java    乱码修复
    ImageActivity.java   图片转换
    PdfActivity.java     PDF 转图片 / 图片合 PDF / PDF <-> PPTX / PDF 抽文本（含版式 DOCX）
    PdfBoxActivity.java  PDF 工具箱：提取页、删页、转方向、瘦身
    ApkActivity.java     导出已装应用的安装包，含 split
    DocActivity.java     文档矩阵、PPTX 导图
    SubtitleActivity.java 字幕转换
    AudioActivity.java   音频提取
    VideoActivity.java   换壳 / GIF / 抽帧 / 音轨
    ConvertActivity.java 万能转码
    Hls.java             m3u8（HLS）索引解析与分片落盘
    CodecActivity.java   编码工具箱
    ZipActivity.java     压缩与解压
    HistoryActivity.java 历史记录
    AboutActivity.java   许可与版本信息
    GuideActivity.java   使用说明页（目录跳转 + 正文读取）
    Picker.java          文件选择与类型判断
    History.java         最近 120 条输出记录
    Ui.java              通用界面工具
    core/                无 Android 依赖的转换实现
      DocMatrix.java     文档矩阵入口
      DocConverter.java  docx / xlsx / pptx 文本提取（Word 表格按表格读）
      DocxWriter.java    DOCX 生成（多行文本框、真表格）
      XlsxWriter.java    XLSX 生成
      Odf.java           ODT / ODS / ODP 读写
      Epub.java          EPUB 读写
      Rtf.java           RTF 文本提取
      PdfText.java       PDF 文字层提取
      PdfLayout.java     PDF 版式解析（坐标、图片、形状、旋转、表格、并段）
      PdfFlow.java       分栏识别与相邻行并段
      PdfTable.java      表格线识别与格内文字归位
      PdfPages.java      PDF 页面级重写（提取 / 删页）
      PdfExport.java     文本排版成 PDF
      PptxReader/PptxWriter.java  PPTX 读写
      Subtitle.java      字幕格式解析与生成
      Ffmts.java         FFmpeg 参数构造与执行
      Ooxml.java         ZIP / XML 工具
tools/                   构建脚本
docs/                    使用说明、构建说明
```

## 已知限制

- 不含 OCR，图片和扫描版 PDF 不能转成文字。
- 不支持相机 RAW、SVG 渲染、JXL、AVIF 编码、heic/heif。
- 不支持 doc / wps / wpt / et / ett / dps / dpt / xls / ofd / mobi 这类旧二进制格式。
- 不支持音乐平台加密格式。
- PDF 转 XLSX、PPTX 转 ODP 没做。
- Office 文档之间转换只处理文字和表格，不保留多栏、SmartArt、公式这些版式。
- PDF 转 DOCX 按页面坐标摆放：带文字层的页不按页里标的旋转走（那多是导出时写错），扫描件才照标的转正；横排文字里夹竖排装饰线时分栏判断偏保守，宁可并成一段也不乱拆。
- PDF 工具箱只做单文件内部的挑页、删页、转方向、瘦身，不合并多个 PDF。瘦身对结构本来干净的文件可能变大几百字节，状态行照实写。输出用经典 xref 表，用对象流写的原件被个别阅读器打开时会被重新优化一遍。
- APK 提取只列带启动入口的应用；分片应用要主包与分片一起装。
- GIF 单次最长 10 分钟；超过 60 秒会自动降到 10 帧/秒（更长的降到 8 帧/秒）并压到 480 px / 320 px，体积仍然不小。帧率高于 20 时部分浏览器播放速度可能不准。
- 视频转码本身没有时长上限，限制来自空间和耗时：转码前会按「输入 + 1.2 倍输入 + 100 MB」检查剩余空间，不够会直接说明缺多少；工作缓存放应用外部私有目录（`Android/data/<包名>/files/cache/`），不会被系统当垃圾清掉。10 分钟 1080p 大约要 1 到 4 分钟，转码中会显示进度和预计剩余时间，超过 5 分钟会提示保持前台、插电。
- 单次读取的文件上限 256 MB，超出会直接提示。
- 压缩只做 ZIP，不支持 RAR、7z 和加密压缩包；单包条目不超过 20000 条，解压后总量不超过 2 GB。
- 平板和横屏是整页居中、首页多列；PDF 与文档页在 600dp 以上改左右双栏；旋转屏幕不再中断正在进行的转换。
- 本地 m3u8 只支持索引和分片都在手机上、且能被一并选中的情况；在线 http(s) m3u8、密钥要从网络取的 AES-128 加密 HLS 不支持（应用不联网）。分片文件名与索引里写的相对路径必须一致。多选时如果少勾了分片，会立刻列出缺哪几个，不必等转码失败；只勾索引文件时按同目录兄弟文件去找分片。同一个 .ts 被 EXT-X-BYTERANGE 切成几段引用时只落一份。


## 许可

GPL-3.0-or-later。内置 ffmpeg-kit-full-gpl，包含 x264、x265，因此整体按 GPL 分发。第三方组件与上游源码地址见 `THIRD_PARTY_NOTICES.md`。

H.264 / H.265 涉及专利池授权，本项目未取得许可，请勿用于商业分发。本项目与「格式工厂 / FormatFactory」无关。




