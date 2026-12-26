# 导航与安全区回归检查

本次对照基线为 `42791d1`。参考 DeltaHarmonica 的
[NavigationLens.kt](https://github.com/HuanHren/DeltaHarmonica/blob/3653b4935e86a2db2607191844d1379200f5f1c9/app/src/main/java/com/huanhren/deltaharmonica/ui/NavigationLens.kt)
和 [FloatingStudioBar.kt](https://github.com/HuanHren/DeltaHarmonica/blob/3653b4935e86a2db2607191844d1379200f5f1c9/app/src/main/java/com/huanhren/deltaharmonica/ui/FloatingStudioBar.kt)，
以及 [Glasmio 0.1.7 渲染源码](https://repo.maven.apache.org/maven2/io/github/neoruaa/glasmio/glasmio-glass/0.1.7/glasmio-glass-0.1.7-sources.jar)。

## 复现与改动

在兼容版的 Robolectric 环境中，透镜用空绘制修饰符代替 GPU 绘制，保留实际布局、输入和弹簧动画。基线有三项可复现失败。

- `fastTapProducesOneOpticalPulseWithoutDelayingSelection` 在同一帧按下抬起，切页已成功，96 ms 时透镜仍未放大。现为短按保留 100 ms 的视觉响应，点击照常立即提交，减少动态效果时禁用放大。
- `shortLandscapeRailLetsUserReachLastDestination` 在 760 × 280 dp 横屏无法滚动到最后一项。侧栏加入独立滚动。页面、迷你播放器和导航共享系统栏与显示挖孔的并集，只扣除一次。保留全屏主题底色。
- `initialSearchTermNeverAppearsInBridgeDiagnostics` 发现 Activity 已脱敏后，页面仍会将外部搜索词打印到日志。移除两处含搜索词及错误正文的日志。

另保留同帧取消手势的回归测试，基线该项已通过。拖动结束与取消都重新追踪选中位置，限制弹簧越界。光学透镜上下最大各突出 15 dp，与播放器保留至少 5 dp 间距。普通材质保留原来的 8 dp 间距。

修复后，在 `testLegacyDebugUnitTest` 定向运行中，`PreviewRenderTest` 10 项、
`LiquidBottomBarTest` 9 项及 `NavigationMaterialPolicyTest` 6 项共 25 项均通过，无跳过。
这次混合运行共 107 项，其中 1 个音频测试失败，音频结果以主线复测为准。

## 渲染核对

Glasmio 的 `DrawBackdropModifier.kt` 默认按原分辨率记录，源坐标平移量为 `padding`。
现有 AGSL 在计算透镜中心时扣除了该平移量。
保留页面和图标文字两张独立纹理、可见副本裁剪、光学层真实布局尺寸和拖动形变。
兼容版继续使用普通材质，API 31–32 仅模糊，API 33 以上且硬件加速可用时才启用实时折射。

## 尚需设备逐项核对

1. 同一首本地合成测试音频显示迷你播放器，分别检查亮暗主题、状态栏图标、发现标题以及大字体下图标和标签的间距。
2. 在高对比的列表文字上快速点按、慢拖、反向拖动并取消。检查背景及图文实际放大折射、边缘重影、弹簧回位、焦点轮廓和掉帧。
3. 在系统手势和三键导航下旋转到两侧横屏，检查挖孔遮挡和最后一项可达性。切回普通材质并开启减少动态效果复查。
4. 以上 GPU 与系统窗口表现不能从单元测试或 Paparazzi 结果推断。
