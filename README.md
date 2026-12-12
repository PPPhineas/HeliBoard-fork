# HeliBoard Voice

HeliBoard Voice 是基于 HeliBoard 4.0 的 Android 输入法，定制代码在 `material3-asr` 分支。键盘采用 Gboard 风格的圆角键帽和工具栏，支持离线中文全拼、拼音滑行、中文手写、英文输入和可选的 DeepSeek 语音转写。

## 构建和安装

克隆时指定分支，即可取得本页对应的源码。

```sh
git clone --branch material3-asr https://github.com/PPPhineas/HeliBoard-fork.git
cd HeliBoard-fork
```

本分支使用 Gradle Wrapper、Android SDK Platform 36 和 NDK `28.2.13676358`，已在 JDK 21 下构建。ML Kit 19 要求 Android 6.0（API 23）及以上。下面的 PowerShell 命令会构建调试版 APK，并通过 ADB 安装到已连接的手机。

```powershell
.\gradlew.bat :app:assembleDebugNoMinify
adb install -r app/build/outputs/apk/debugNoMinify/HeliBoard_4.0-debugNoMinify.apk
```

在 macOS 或 Linux 上，构建命令为 `./gradlew :app:assembleDebugNoMinify`。安装后打开 **HeliBoard Voice**，按引导启用键盘，并在系统输入法选择器中选中它。

## 中文和英文输入

- **中文全拼**：点底行「中/英」切到「中」，逐键输入 `nihao`，按空格即可选中首个候选「你好」。APK 内置 65,105 条拼音词条，离线可用。[拼音词库](app/src/main/assets/pinyin)
- **英文**：切到「英」即可使用内置的美式英语词典。字母键帽始终显示大写，实际输入的大小写由 Shift 和自动大写设置决定。
- **更多候选**：输入拼音后，点候选栏右端的向下箭头可以展开多行候选，点词上屏，点向上箭头收起。
- **拼音滑行**：切到「中」，沿 N → I → H → A → O 滑动一次，再点候选「你好」。键盘用本地拼音词库匹配轨迹；生僻拼写或不在词库中的词可改用逐键输入。
- **中文手写**：打开四格菜单，点「中文手写」。首次使用会联网下载 Google ML Kit 简体中文手写模型，下载完成后可离线书写，点候选即可上屏。四角按钮切换半屏和全屏，点退格撤去一笔，长按退格清空。[ML Kit 数字墨迹识别](https://developers.google.com/ml-kit/vision/digital-ink-recognition)
- **工具和符号**：点左上角四格按钮打开工具菜单，左右滑动翻页。点右下角铅笔进入编辑，长按工具拖到上方工具栏可添加或排序，拖回菜单可移除，点对勾结束。中文布局的「符号 → 更多」可以按类别选符号。锁形图标控制选完符号后是否留在面板。菜单中的「切换输入法」打开系统选择器。
- **剪贴板**：新截屏和复制的文字按时间混排在「最近」的双列卡片中。点文字即可粘贴，点截屏可粘贴到支持图片的输入框。截屏后三分钟内打开支持该图片格式的输入框，建议栏中央会显示带圆形预览的「屏幕截图」按钮。点按钮粘贴原图，长按可收起这条建议。如果之后又复制了文字，建议栏会优先显示新复制的内容。长按逗号也可以打开剪贴板。长按卡片可固定，点右上角铅笔可多选管理。从剪贴板移除截屏只会隐藏该卡片。首次使用可在「提示」中选择截屏文件夹，之后可在剪贴板设置中更换。未固定的截屏按剪贴板保留时间显示，最多 8 张。

### 启用英文滑行输入

1. 下载与手机 CPU 架构匹配的 `libjni_latinimegoogle.so`。不确定架构时，运行 `adb shell getprop ro.product.cpu.abi` 查看。该闭源库需要单独安装。[滑行库下载（按架构）](https://github.com/erkserkserks/openboard/tree/46fdf2b550035ca69299ce312fa158e7ade36967/app/src/main/jniLibs)
2. 在 HeliBoard 设置中搜索「加载滑行输入库」，选中下载的文件。重新调出键盘，在设置里确认「启用滑行输入」已打开。
3. 切到「英」，从单词首字母依次滑过其余字母后抬手。已在 ARM64 手机上验证两种手势：从 **T** 滑到 **O** 输入 `to`，沿 **H → E → L → O** 连续滑动输入 `hello`。中文滑行使用分支自带的拼音识别逻辑。

## DeepSeek 语音输入

打开 **HeliBoard 设置 → 语音输入**，输入自己的 DeepSeek API Key，点「确定」并授予麦克风权限。中文全拼和英文键入都可以在没有密钥时使用。

| 操作 | 录音和转写行为 |
| --- | --- |
| 横滑空格 | 手指落在声纹图标所在的空格键后直接左右滑动，即可移动光标。 |
| 长按空格 | 按住说话，原地松开即提交。滑向「撤回」或「发送」时，对应按钮会高亮。松开后丢弃录音或把转写结果插入当前输入框。 |
| 撤销已插入的文字 | 点建议栏中央的「撤销」，可撤销本次语音插入。 |

提交时，键盘会将整段 WAV 录音发给 DeepSeek，收到文本后写入当前输入框。服务按音频时长计费。已在 Android 真机上验证长按空格录音、松开提交，以及将 DeepSeek 返回的中文转写写入当前输入框。[DeepSeek 语音转文字 API](https://api-docs.deepseek.com/guides/asr/) · [本分支验证记录](design-qa.md)

## 来源与许可

本项目沿用 HeliBoard 的 GPL-3.0 许可，保留 OpenBoard 和 AOSP Keyboard 的贡献。中文词库由 AOSP PinyinIME 词表转换而来，采用 Apache-2.0 许可。上游图标采用 CC BY-SA 4.0 许可。中文手写使用 Google 提供的 ML Kit SDK 和模型。[项目许可](LICENSE) · [拼音词库许可](app/src/main/assets/pinyin/LICENSE) · [图标许可](LICENSE-CC-BY-SA-4.0) · [ML Kit 条款](https://developers.google.com/ml-kit/terms)

自定义键盘布局、参与开发或查找上游功能说明，可查阅以下文档。[布局文档](layouts.md) · [贡献指南](CONTRIBUTING.md) · [上游 HeliBoard Wiki](https://github.com/HeliBorg/HeliBoard/wiki)
