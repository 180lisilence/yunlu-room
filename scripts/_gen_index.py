# -*- coding: utf-8 -*-
import os, json, glob, datetime, sys

BASE = "/www/wwwroot/yunlu"
NOW = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")

rows = []
for p in sorted(glob.glob(BASE + "/yunlu-space-*.apk"), reverse=True):
    n = os.path.basename(p)
    s = os.path.getsize(p)
    mt = datetime.datetime.fromtimestamp(os.path.getmtime(p)).strftime("%Y-%m-%d %H:%M")
    rows.append((n, f"{s/1048576:.1f} MB", mt))

tr = "".join(
    f'<tr><td><a href="{n}">{n}</a></td><td>{sz}</td><td>{mt}</td></tr>'
    for n, sz, mt in rows
)

style = ("body{background:#12131a;color:#e6e8ef;font-family:-apple-system,"
         '"Segoe UI","Microsoft YaHei",sans-serif;margin:0;padding:32px 20px}'
         "h1{font-size:20px;font-weight:600;margin:0 0 6px}"
         "p.sub{color:#8b90a0;font-size:13px;margin:0 0 22px}"
         "table{border-collapse:collapse;width:100%;max-width:760px;font-size:14px}"
         "th,td{text-align:left;padding:10px 12px;border-bottom:1px solid #23252e}"
         "th{color:#8b90a0;font-weight:500;font-size:13px}"
         "a{color:#7fb2ff;text-decoration:none}a:hover{text-decoration:underline}"
         ".card{background:#1a1c25;border:1px solid #23252e;border-radius:12px;padding:20px;max-width:820px}")

html = (
    '<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">'
    '<meta name="viewport" content="width=device-width,initial-scale=1">'
    "<title>云麓空间 · 版本下载</title><style>" + style + "</style></head><body>"
    '<div class="card"><h1>云麓空间 · 版本下载</h1>'
    f'<p class="sub">最新清单 <a href="version.json">version.json</a> | 内测清单 '
    '<a href="version-beta.json">version-beta.json</a> | 官网 '
    '<a href="https://180lisilence.github.io/yunlu-room/">GitHub Pages</a> | '
    + NOW + '</p><table><thead><tr><th>APK</th><th>Size</th><th>Uploaded</th></tr></thead>'
    f"<tbody>{tr}</tbody></table></div></body></html>"
)

open(BASE + "/index.html", "w", encoding="utf-8").write(html)
print("index rows:", len(rows))
