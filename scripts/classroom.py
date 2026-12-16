"""固定 6 席 × 3 站位的空白盲测表与实拍核算。"""
import argparse
import csv
from pathlib import Path


# Sight.kt (LF 源码 SHA-256 efa3af58…) 输出，默认 Room / Focus，按 0、−25、−70 cm 排列。
SEATS = {
    (1, 1): ("RDB", (0, 0, 0)),
    (1, 3): ("QPG", (51, 0, 0)),
    (3, 1): ("INA", (0, 27, 0)),
    (3, 3): ("OKH", (51, 0, 0)),
    (6, 1): ("FEL", (0, 51, 0)),
    (6, 3): ("CJM", (51, 0, 0)),
}
CODES = sorted(code for codes, _ in SEATS.values() for code in codes)
HEADER = ["照片代号", "观察"]


def sheets():
    shots = "".join(
        f"<tr><td>{r} 排 {c} 座<td>{(c-3)*.94:.2f} / {r+2.5:.2f}<td><td>{a}<td>{b}<td>{d}"
        for (r, c), ((a, b, d), _) in SEATS.items()
    )
    blind = "".join(f"<tr><td>{code}<td>○ 0　　 ○ 1　　 ○ 2　　 ○ ?<td>" for code in CODES)
    return f"""<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>最后一排 · 现场核验</title>
<style>
@page {{size:A4; margin:15mm}}
body {{margin:0; font:11pt/1.55 "Microsoft YaHei",sans-serif; color:#172e32}}
section {{break-after:page}} h1 {{font-size:20pt; margin:0 0 4mm}} h2 {{font-size:14pt}}
table {{width:100%; border-collapse:collapse; font-size:10pt; text-align:center}}
th,td {{border:1px solid #798684; height:9mm}} th {{color:#125f55}}
section td {{height:13mm}} p {{margin:3mm 0}} b {{color:#125f55}}
</style>
<section><h1>最后一排　/　01　拍摄者留存</h1>
<p>日期 __________　教室代号 __________　版本 __________　照明 __________</p>
<p>空教室，选「信号增益」原高度。面向幕布，向右为正。讲者距幕 1 m，
三处站位均从幕布中线量起。每席固定镜头，镜头高 1.20 m，三张照片的焦距、方向、曝光不变。</p>
<p>目标画面 3.60 × 2.025 m，下沿高 1 m。负号宽 16 cm、高 3.4 cm，中心在中线上，离地 1.65 m。
同一位讲者全程保持相同姿势。参考肩宽 46 cm、身高 1.766 m。</p>
<h2>先记录实际布置，长度用米</h2>
<p>画面宽 × 高 __________　下沿离地 ______　负号中心横距 / 高度 __________</p>
<p>负号宽 × 高 __________　讲者身高 / 肩宽 __________　距幕 ______</p>
<p>实际三个横坐标（厘米） __________　其他遮挡或偏差 _____________________</p>
<h2>每拍一张，按表中代号命名并打勾</h2>
<table><tr><th>位置<th>目标横距 / 距幕<th>实测横距 / 距幕 / 高<th>0 cm<th>−25 cm<th>−70 cm
{shots}</table>
<p>原片留在本机。将副本按代号 A 到 R 排列，去掉时间、文件名中的站位信息及可识别个人信息。只交照片副本和第 2 页给判读者。</p>
<p>现场备注 ________________________________________________________</p>
</section>
<h1>最后一排　/　02　照片判读</h1>
<p>日期 __________　批次 __________　只看打乱顺序的照片。判断数字 6 前方的负号区域有没有被挡，按实拍轮廓圈一项。无法分辨时请圈问号，未看留空。</p>
<p><b>0</b> 无遮挡　　 <b>1</b> 部分遮挡　　 <b>2</b> 全部遮挡　　 <b>?</b> 无法判断</p>
<table><tr><th style="width:15%">照片代号<th style="width:45%">观察<th>备注
{blind}</table>
<p>如需改判，注明原因。核算前将纸面记录留存，按代号转录到 CSV。</p></html>"""


def blank(path):
    form = path.with_suffix(".html")
    if form.exists() or path.exists():
        raise ValueError("已有同名表格，请另取文件名。")
    with path.open("x", encoding="utf-8-sig", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(HEADER)
        writer.writerows((code, "") for code in CODES)
    with form.open("x", encoding="utf-8") as file:
        file.write(sheets())
    print(f"空表 {path}，打印 {form}。")


def score(path):
    seen = {}
    with path.open(encoding="utf-8-sig", newline="") as file:
        rows = csv.reader(file, strict=True)
        if next(rows, None) != HEADER:
            raise ValueError("表头应为 照片代号,观察")
        for number, row in enumerate(rows, 2):
            if len(row) != 2:
                raise ValueError(f"第 {number} 行应有两列")
            code, result = (s.strip() for s in row)
            if code not in CODES or code in seen:
                raise ValueError(f"第 {number} 行代号无效或重复")
            if result not in ("", "0", "1", "2", "?", "？"):
                raise ValueError(f"第 {number} 行观察须留空或填 0、1、2、?")
            seen[code] = result
    missing = [code for code in CODES if not seen.get(code)]
    unknown = [code for code in CODES if seen.get(code) in ("?", "？")]
    print(f"未录入 {len(missing)} {' '.join(missing)}　无法判断 {len(unknown)} {' '.join(unknown)}")
    if missing or len(unknown) == len(CODES):
        print("记录未齐或没有可判照片，暂不解盲。")
        return
    actual = {k: v != "0" for k, v in seen.items() if k not in unknown}
    errors = {"误报": 0, "漏报": 0}
    for (r, c), (codes, counts) in SEATS.items():
        for code, cm, hits in zip(codes, (0, -25, -70), counts):
            if code in actual and actual[code] != (hits > 0):
                kind = "误报" if hits else "漏报"
                errors[kind] += 1
                print(f"{kind} {code}　{r} 排 {c} 座　{cm} cm　预测 {hits}/51　实拍代码 {seen[code]}")
    print(f"可判 {len(actual)}/18　误报 {errors['误报']}　漏报 {errors['漏报']}")
    for index, cm in enumerate((-25, -70), 1):
        pairs = [(actual[s[0]], actual[s[index]]) for s, _ in SEATS.values()
                 if s[0] in actual and s[index] in actual]
        if pairs:
            print(f"实拍 0 → {cm} cm　配对 {len(pairs)}/6　恢复 {pairs.count((True, False))}　新受挡 {pairs.count((False, True))}")
        else:
            print(f"实拍 0 → {cm} cm　无可配对座位")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("--new", action="store_true", help="新建空白 CSV 与两页打印表")
    args = parser.parse_args()
    if args.csv.suffix.lower() != ".csv":
        parser.error("请指定 CSV 文件")
    try:
        (blank if args.new else score)(args.csv)
    except (OSError, ValueError, csv.Error) as error:
        parser.error(str(error))
