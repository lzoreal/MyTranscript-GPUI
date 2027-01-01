# 叠图对齐量：在指定横向条带里逐列取最亮像素，找出所有可见元素（文字/边框/图标/色块）的 x 区间，
# 按最近中心把「参考」和「我们」配对，输出 起始-结束/宽度/中心偏差。用来替代肉眼数像素。
#
# 用法：
#   python align.py 参考.png 我们.png --band 650,696 [--thr 38] [--tol 3] [--x0 0] [--x1 0]
#
# 退出码：任一元素中心偏差超过 --tol，或有元素配不上 → 1
import sys
from PIL import Image


def arg(name, default):
    for a in sys.argv[1:]:
        if a.startswith(f"--{name}="):
            return a.split("=", 1)[1]
    return default


ref_path, our_path = sys.argv[1], sys.argv[2]
y0, y1 = (int(v) for v in arg("band", "650,696").split(","))
thr = float(arg("thr", 38))
tol = float(arg("tol", 3))
x0 = int(arg("x0", 0))
x1 = int(arg("x1", 0))


def spans(path):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    left, right = x0, (x1 or w)
    px = im.load()
    runs, start = [], None
    for x in range(left, min(right, w)):
        on = False
        for y in range(y0, min(y1, h)):
            r, g, b = px[x, y]
            if (r + g + b) / 3 > thr:
                on = True
                break
        if on:
            if start is None:
                start = x
        elif start is not None:
            runs.append((start, x - 1))
            start = None
    if start is not None:
        runs.append((start, right - 1))
    return runs


A, B = spans(ref_path), spans(our_path)
print("参考区间                 我们区间                  Δ中心   Δ宽")
worst, failed, used = 0.0, 0, set()
for s, e in A:
    c = (s + e) / 2
    best, bestd = None, 1e9
    for i, (bs, be) in enumerate(B):
        if i in used:
            continue
        d = abs((bs + be) / 2 - c)
        if d < bestd and d < 40:
            bestd, best = d, i
    if best is None:
        print(f"{f'{s}-{e} ({e - s + 1}px)':<24} 未匹配")
        failed += 1
        continue
    used.add(best)
    bs, be = B[best]
    dc, dw = (bs + be) / 2 - c, (be - bs) - (e - s)
    worst = max(worst, abs(dc))
    if abs(dc) > tol:
        failed += 1
    print(f"{f'{s}-{e} ({e - s + 1}px)':<24} {f'{bs}-{be} ({be - bs + 1}px)':<24} {dc:6.1f} {dw:5d}")

print(f"\n最大中心偏差 {worst:.1f}px（容差 {tol}px）")
sys.exit(1 if failed else 0)
