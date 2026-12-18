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
TAG = "v3.1.0.008"
NAME = "云麓空间 3.1.0.008"
BODY = (
    "## 3.1.0.008（versionCode 31008）\n\n"
    "- 重复文件检测升级为三层过滤：大小分桶 → 16KB 头部哈希预筛 → 内容指纹确认，大文件抽样多块哈希。\n"
    "- Shizuku 批量冻结/解冻规则，自动跳过自身、桌面与核心系统组件，区分成功与 ROM 拒绝。\n"
    "- 隐私评分补充后台占比、被拒后重试、闲置后台活动等可解释信号。\n"
    "- 应用列表支持导出/导入与换机比对建议；新增高级筛选、90 天未启动归档建议、自启接收器识别、追踪器原生库扫描、权限分组、无线 ADB 配对引导。\n"
    "- 平板/折叠屏宽屏列表-详情双栏；统一操作结果归类。\n\n"
    "安装包：`yunlu-space-3.1.0.008.apk`\n"
)
APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31008_3.1.0.008.apk"
ASSET = "yunlu-space-3.1.0.008.apk"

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
