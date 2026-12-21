#!/usr/bin/env python3
"""Muse 健康桥 icon: dark rounded square, gradient pulse line, leaf dot."""
import math, pathlib
from PIL import Image, ImageDraw, ImageFilter

BASE = pathlib.Path.home()/"workspace/research/vivo-watch-health/bridge/android/res"

def lerp(a, b, t): return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(3))

def render(size):
    S = size*4  # supersample
    img = Image.new("RGBA", (S, S), (0,0,0,0))
    # diagonal gradient background, clipped to rounded square
    grad = Image.new("RGB", (S, S))
    top, bottom = (28,28,46), (5,8,18)  # indigo-black
    px = grad.load()
    for y in range(S):
        c = lerp(top, bottom, y/S)
        for x in range(0, S, 8):
            for dx in range(8):
                if x+dx < S: px[x+dx, y] = c
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0,0,S-1,S-1], radius=int(S*0.225), fill=255)
    img.paste(grad, (0,0), mask)
    d = ImageDraw.Draw(img, "RGBA")
    # soft glow behind pulse
    glow = Image.new("RGBA", (S,S), (0,0,0,0))
    gd = ImageDraw.Draw(glow)
    pts_rel = [(0.14,0.52),(0.34,0.52),(0.42,0.36),(0.52,0.68),(0.60,0.44),(0.66,0.52),(0.86,0.52)]
    pts = [(x*S, y*S) for x,y in pts_rel]
    gd.line(pts, fill=(48,209,88,160), width=int(S*0.075), joint="curve")
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(S*0.03)))
    # gradient pulse line (green -> teal), drawn segment by segment
    d = ImageDraw.Draw(img, "RGBA")
    green, teal = (48,209,88), (46,196,166)
    total = sum(math.dist(pts[i], pts[i+1]) for i in range(len(pts)-1))
    done = 0
    for i in range(len(pts)-1):
        seg = math.dist(pts[i], pts[i+1]); steps = max(2, int(seg/4))
        for j in range(steps):
            t0, t1 = j/steps, (j+1)/steps
            p0 = (pts[i][0]+(pts[i+1][0]-pts[i][0])*t0, pts[i][1]+(pts[i+1][1]-pts[i][1])*t0)
            p1 = (pts[i][0]+(pts[i+1][0]-pts[i][0])*t1, pts[i][1]+(pts[i+1][1]-pts[i][1])*t1)
            c = lerp(green, teal, (done+seg*t0)/total)
            d.line([p0,p1], fill=c+(255,), width=int(S*0.055))
            r = S*0.0275
            d.ellipse([p0[0]-r,p0[1]-r,p0[0]+r,p0[1]+r], fill=c+(255,))
        done += seg
    # leaf: pointed-oval (vesica) shape with a curved vein
    leaf = Image.new("RGBA", (S,S), (0,0,0,0))
    ld = ImageDraw.Draw(leaf)
    cx, cy, L, W = S*0.73, S*0.26, S*0.20, S*0.105
    pts_top, pts_bot = [], []
    for i in range(41):
        t = i/40
        x = cx - L/2 + L*t
        bulge = W/2 * (math.sin(math.pi*t) ** 0.75)
        pts_top.append((x, cy - bulge))
        pts_bot.append((x, cy + bulge*0.82))
    ld.polygon(pts_top + pts_bot[::-1], fill=(126,217,87,255))
    vein = [(cx - L/2 + L*(i/40), cy - W*0.10*math.sin(math.pi*i/40)) for i in range(41)]
    ld.line(vein, fill=(24,77,36,255), width=max(2,int(S*0.011)))
    leaf = leaf.rotate(38, center=(cx,cy), resample=Image.BICUBIC)
    img.alpha_composite(leaf)
    return img.resize((size,size), Image.LANCZOS)

for folder, size in [("mipmap-mdpi",48),("mipmap-hdpi",72),("mipmap-xhdpi",96),
                     ("mipmap-xxhdpi",144),("mipmap-xxxhdpi",192)]:
    out = BASE/folder; out.mkdir(parents=True, exist_ok=True)
    render(size).save(out/"ic_launcher.png")
render(512).save("/tmp/ic_launcher_preview.png")
print("icons written")
