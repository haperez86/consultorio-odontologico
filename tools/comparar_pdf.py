"""Reproducible visual comparison between two PDFs (e.g. a base PDF and the final PDF issued by the app).

Usage:
    python -I tools/comparar_pdf.py <label> <base.pdf> <final.pdf> <outdir>

Requirements (Python 3.9+):
    pip install PyMuPDF numpy Pillow

For every page it writes <outdir>/<label>_p<N>.png (base | final | overlay side by side) and
<outdir>/<label>_informe.json with the changed-pixel ratio, the changed regions with the words printed there and
the base words that are missing or moved in the final PDF (an accidental alteration would show up there).
It only reads the two PDFs given as arguments and needs no other file. Run it on synthetic or authorised
documents: the output images and report contain the page content.
"""
import os, sys, json

try:
    import pymupdf, numpy as np
    from PIL import Image, ImageDraw
except ImportError as e:
    sys.exit(f"Missing dependency ({e.name}). Install with: pip install PyMuPDF numpy Pillow")

DPI = 110
if len(sys.argv) != 5:
    sys.exit(__doc__)
label, base_p, final_p, out = sys.argv[1:5]
os.makedirs(out, exist_ok=True)
base, final = pymupdf.open(base_p), pymupdf.open(final_p)
report = {"label": label, "base_pages": base.page_count, "final_pages": final.page_count, "pages": []}

def render(page):
    pix = page.get_pixmap(dpi=DPI, colorspace=pymupdf.csRGB)
    return np.array(Image.frombytes("RGB", (pix.width, pix.height), pix.samples))

def regions(mask, cell=8, grow=2):
    h, w = mask.shape
    gh, gw = (h + cell - 1) // cell, (w + cell - 1) // cell
    grid = np.zeros((gh, gw), bool)
    ys, xs = np.nonzero(mask)
    grid[ys // cell, xs // cell] = True
    seen = np.zeros_like(grid)
    boxes = []
    for y in range(gh):
        for x in range(gw):
            if grid[y, x] and not seen[y, x]:
                stack, comp = [(y, x)], []
                seen[y, x] = True
                while stack:
                    cy, cx = stack.pop(); comp.append((cy, cx))
                    for dy in range(-grow, grow + 1):
                        for dx in range(-grow, grow + 1):
                            ny, nx = cy + dy, cx + dx
                            if 0 <= ny < gh and 0 <= nx < gw and grid[ny, nx] and not seen[ny, nx]:
                                seen[ny, nx] = True; stack.append((ny, nx))
                cy = [c[0] for c in comp]; cx = [c[1] for c in comp]
                boxes.append((min(cx) * cell, min(cy) * cell, (max(cx) + 1) * cell, (max(cy) + 1) * cell))
    return boxes

for i in range(min(base.page_count, final.page_count)):
    a, b = render(base[i]), render(final[i])
    if a.shape != b.shape:
        report["pages"].append({"page": i + 1, "error": "different size", "base": a.shape, "final": b.shape}); continue
    diff = np.abs(a.astype(int) - b.astype(int)).max(axis=2) > 40
    boxes = regions(diff)
    scale = 72.0 / DPI
    regs = []
    for (x0, y0, x1, y1) in boxes:
        rect = pymupdf.Rect(x0 * scale - 2, y0 * scale - 2, x1 * scale + 2, y1 * scale + 2)
        words = [w[4] for w in final[i].get_text("words") if pymupdf.Rect(w[:4]).intersects(rect)]
        old = [w[4] for w in base[i].get_text("words") if pymupdf.Rect(w[:4]).intersects(rect)]
        regs.append({"bbox_px": [x0, y0, x1, y1], "final_words": words[:14], "base_words_there": old[:14]})
    bw = {(w[4], round(w[0] / 2), round(w[1] / 2)) for w in base[i].get_text("words")}
    fw = {(w[4], round(w[0] / 2), round(w[1] / 2)) for w in final[i].get_text("words")}
    missing = sorted(bw - fw)
    img_a, img_b = Image.fromarray(a), Image.fromarray(b)
    ov = np.array(Image.fromarray(a).convert("L").convert("RGB")); ov[diff] = (220, 20, 20)
    ov = Image.fromarray(ov); d = ImageDraw.Draw(ov)
    for (x0, y0, x1, y1) in boxes:
        d.rectangle((x0 - 3, y0 - 3, x1 + 3, y1 + 3), outline=(0, 90, 255), width=2)
    sheet = Image.new("RGB", (a.shape[1] * 3 + 20, a.shape[0]), "white")
    for k, im in enumerate((img_a, img_b, ov)):
        sheet.paste(im, (k * (a.shape[1] + 10), 0))
    sheet.save(f"{out}/{label}_p{i+1}.png")
    report["pages"].append({"page": i + 1, "changed_pixel_ratio": round(float(diff.mean()), 5), "regions": len(regs),
                            "base_words_missing_or_moved": [list(m) for m in missing][:30], "n_missing": len(missing), "details": regs})
json.dump(report, open(f"{out}/{label}_informe.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(label, "pages", base.page_count, final.page_count)
for p in report["pages"]:
    print(" p%d ratio=%s regions=%s missing=%s" % (p["page"], p.get("changed_pixel_ratio"), p.get("regions"), p.get("n_missing")))
