# scripts

本目录存放开发与审查辅助脚本（不参与 Android 构建与 CI）。

## `screenshot_diff_report.py`

对比两个 git 提交之间变更的 Roborazzi PNG 截图，通过 `git show` 直接读取图像（无需 checkout），输出包含变化像素比例、变化区域包围盒、像素方差/主色占比、同组中位数离群检测与建议目视清单的 Markdown 报告。退出码恒为 0。

依赖：Python 3 标准库 + Pillow。

```bash
python3 scripts/screenshot_diff_report.py <base> <head> \
  [--paths 'hipda/src/test/snapshots/images/*.png'] \
  [--threshold 8] \
  [--outlier 3.0] \
  [--expect-region x,y,w,h]
```
