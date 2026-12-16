# 《最后一排》1.1 · 拖动复测

把右侧色带从左拖到右，再拖回来。这个动作同时改变讲者站位、受挡分布和座位窗画面。下表是同一台 PICO OS 6 模拟器的实测，两个版本都开启全班视线，避免把少画 29 条线算成算法收益。

| 14 次拖动 | 1.0 | 1.1 交付包 |
| --- | ---: | ---: |
| 应用平均 FPS | 32.95 | 35.00 |
| 空间引擎平均 FPS | 22.63 | 22.53 |
| 应用 CPU 指标均值 | 73.33% | 62.49% |
| 状态处理到模型与座位窗回调均结束，中位数 | 67.25 ms | 23.47 ms |
| 同上，第 95 百分位 | 92.39 ms | 41.40 ms |

1.1 默认只显示本席，拖动时应用平均 39.05 FPS，空间引擎 21.79 FPS，应用 CPU 指标为 44.32%。176 对回调耗时中位数为 15.50 ms，第 95 百分位为 29.26 ms。单线为减少交叉而设。三窗静置时，1.0 和 1.1 的应用帧率分别为 59.79 和 60.00，应用 CPU 指标分别为 15.73% 和 15.02%。连续点击时为 57.11 和 58.74 FPS。

上表使用干净目录构建、与已安装文件散列一致的交付包。相同源码的增量编译产物有一处 Compose 状态标记指令差异，实测开启全班视线为 38.58 FPS，单席模式两次分别为 37.53 和 37.47 FPS。上述增量包成绩单独保留。复测时请从新目录构建，或先运行 `:app:clean`。

## 怎样复测

1. 使用独占的 PICO Emulator 6.3.0，默认相机、右手柄、2560 × 2558。安装本项目的 Debug APK。点「重来」，核对第 6 排第 3 座、讲者居中、12 席受挡。1.1 可点「全班视线」与 1.0 的开场匹配。
2. 先记录 `adb -s emulator-5554 shell getprop debug.sprt.fps.log` 的原值，在专用测试环境临时设为 1。复测完恢复原值。先测空场、三窗静置和点击，再测拖动。空场将采样命令的包名换成 `none`。点击使用 [长稳脚本](../scripts/soak.py)。
3. 另开一个 PowerShell，运行以下命令。每组 20 秒，取得 19 个逐秒记录，应用 CPU 有效 18 个。缺失的样本不按零计算。

```powershell
pico-cli perf live run --device emulator-5554 --package com.bykite.lastrow --duration 20 --save --output sample.json
```

4. 与采集同时开始拖动，使用 PICO Emulator 自带的测试客户端。下方给出本次轨迹。按色带实际位置校准起止点，两端落在约 −80 cm 和 +80 cm，端点会有少许变化。1.0 截图对应的 y 为 0.580、0.588，1.1 为 0.5485、0.5565。拖动前确认没有其他会话使用此设备。

```powershell
$client = '<安装目录中的 emulator-test-server-client/client.py>'
for ($i = 0; $i -lt 14; $i++) {
    $path = 0..12 | ForEach-Object {
        $u = if ($i % 2) { 1 - $_ / 12 } else { $_ / 12 }
        @{ x = 0.789 + 0.125 * $u; y = 0.5485 + 0.008 * $u; atMs = $_ * 60 }
    }
    ($path | ConvertTo-Json -Compress) | python $client --port 20178 drag --source controller --hand right --path - --hold-before-ms 170 --hold-after-ms 100 --wait
    if ($LASTEXITCODE) { throw "Drag $i failed" }
    Start-Sleep -Milliseconds 400
}
adb -s emulator-5554 logcat -d -v time LastRowPerf:I LastRow:I LastRow3D:E AndroidRuntime:E '*:S'
```

## 时间的含义

帧率和 CPU 来自 1.0 原包及 1.1 调试包。旧版未内置回调计时，耗时另取 1.0 源码副本加同一组计时点重跑。每个状态从进入 `Desk.set` 开始，`modelUs` 到三维更新函数完成，`seatUs` 到座位窗 Canvas 完成绘制指令，`submitUs` 单独记录三维更新函数内部耗时。只统计两个回调都完成的同一状态，取两项较大值。两版分别取得 110 和 167 对。中位数取中间值或两值均值，第 95 百分位按序号向上取整。没有计入硬件输入、最终合成与显示扫描。

CLI 的 90 FPS 诊断均未通过，退出应用后的引擎均值为 32.89 FPS。测试时宿主还运行了另一台模拟器，负载会变动。[PICO 模拟器限制](https://developer.picoxr.com/document/pico-cli/emulator-guide/)和[性能手册](https://developer.picoxr.com/document/pico-cli/profiler/)说明了帧率上限与指标含义。模拟器表现不能代替在实体头显上使用发布版复测。
