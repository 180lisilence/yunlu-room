# -*- coding: utf-8 -*-
import io, os, sys, json, hashlib, urllib.request, urllib.error

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

ENV = "E:\\workaddress\\github-token.env"
tok = user = ""
for line in open(ENV, encoding="utf-8"):
    if line.startswith("GITHUB_TOKEN="):
        tok = line.strip().split("=", 1)[1]
    elif line.startswith("GITHUB_USER="):
        user = line.strip().split("=", 1)[1]

OWNER = "180lisilence"
REPO = "yunlu-room"
TAG = "v3.1.0.006"
NAME = "云麓空间 3.1.0.006"
BODY = (
    "## 3.1.0.006（versionCode 31006）\n\n"
    "- 首启引导内主动拉起「读取应用使用记录」授权页，当场授予即可，无需事后进系统设置翻找。\n"
    "- 沿用 3.1.0.005：隐私评分口径、详情页隐私评分、下拉快捷磁贴、桌面存储部件。\n\n"
    "安装包：`yunlu-space-3.1.0.006.apk`\n"
)
APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31006_3.1.0.006.apk"
ASSET = "yunlu-space-3.1.0.006.apk"

def hreq(method, url, data=None, ctype=None):
    req = urllib.request.Request(url, method=method, data=data)
    req.add_header("Authorization", f"Bearer {tok}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("User-Agent", user or "deploy-script")
    if ctype:
        req.add_header("Content-Type", ctype)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")

st, body = hreq("GET", f"https://api.github.com/repos/{OWNER}/{REPO}/releases/tags/{TAG}")
release = json.loads(body) if st == 200 else None

if release is None:
    payload = json.dumps({
        "tag_name": TAG,
        "target_commitish": "main",
        "name": NAME,
        "body": BODY,
        "draft": False,
        "prerelease": False,
    }).encode()
    st, body = hreq("POST", f"https://api.github.com/repos/{OWNER}/{REPO}/releases", payload, "application/json")
    release = json.loads(body)
    print("release created:", st, release.get("html_url"))
else:
    print("release already exists:", release["html_url"])

rid = release["id"]

assets = {a["name"]: a for a in release.get("assets", [])}
if ASSET in assets:
    print("asset exists, skip:", ASSET)
else:
    size = os.path.getsize(APK)
    sha = hashlib.sha256(open(APK, "rb").read()).hexdigest()
    print(f"uploading {ASSET} size={size} sha256={sha}")
    with open(APK, "rb") as f:
        data = f.read()
    up = urllib.request.Request(
        f"https://uploads.github.com/repos/{OWNER}/{REPO}/releases/{rid}/assets?name={ASSET}",
        method="POST", data=data,
    )
    up.add_header("Authorization", f"Bearer {tok}")
    up.add_header("Accept", "application/vnd.github+json")
    up.add_header("Content-Type", "application/vnd.android.package-archive")
    up.add_header("User-Agent", user or "deploy-script")
    with urllib.request.urlopen(up, timeout=120) as r:
        res = json.loads(r.read().decode())
    print("asset uploaded:", res["name"], res["size"], res["browser_download_url"])

print("DONE")
