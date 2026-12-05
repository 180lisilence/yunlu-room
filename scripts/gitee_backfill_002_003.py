# -*- coding: utf-8 -*-
import hashlib, io, os, sys, requests, urllib3
urllib3.disable_warnings()

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

ENV_FILE = r"E:\workaddress\gitee-token.env"
BASE_DIR = r"E:\new-address\9-云麓空间\release"

VERSIONS = [
    ("3.1.0.002", 31002, "接入外部 properties 签名配置"),
    ("3.1.0.003", 31003, "移除收官弹窗、修复返回标签保持、精简关于页"),
]
ARCH_TAG = "apk-archive-2026-12-04"

env = {}
for line in open(ENV_FILE, encoding="utf-8"):
    if "=" in line:
        k, v = line.strip().split("=", 1)
        env[k] = v
USER = env["GITEE_USER"]
TOKEN = env["GITEE_TOKEN"]
BASE = "https://gitee.com/api/v5"
S = requests.Session()
S.verify = False
S.headers["User-Agent"] = "yunlu-archive"


def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for c in iter(lambda: f.read(1 << 20), b""):
            h.update(c)
    return h.hexdigest()


def list_releases(repo):
    r = S.get(f"{BASE}/repos/{USER}/{repo}/releases",
              params={"access_token": TOKEN}, timeout=60)
    r.raise_for_status()
    return r.json()


def get_or_create(repo, tag, body):
    rel = next((x for x in list_releases(repo) if x["tag_name"] == tag), None)
    if rel is None:
        payload = {"access_token": TOKEN, "tag_name": tag, "name": tag, "body": body,
                   "target_commitish": "main", "prerelease": False}
        r = S.post(f"{BASE}/repos/{USER}/{repo}/releases", json=payload, timeout=60)
        if r.status_code >= 300:
            payload["target_commitish"] = "master"
            r = S.post(f"{BASE}/repos/{USER}/{repo}/releases", json=payload, timeout=60)
        r.raise_for_status()
        rel = r.json()
        print(f"  created {repo} {tag} id={rel['id']}")
    else:
        print(f"  reuse {repo} {tag} id={rel['id']}")
    return rel


def upload(repo, rel, asset_name, apk_path):
    rid = rel["id"]
    ra = S.get(f"{BASE}/repos/{USER}/{repo}/releases/{rid}/attach_files",
               params={"access_token": TOKEN}, timeout=60)
    ra.raise_for_status()
    for a in ra.json():
        if a.get("name") == asset_name:
            rd = S.delete(f"{BASE}/repos/{USER}/{repo}/releases/attach_files/{a['id']}",
                          params={"access_token": TOKEN}, timeout=60)
            print(f"  deleted old {asset_name} ({rd.status_code})")
    with open(apk_path, "rb") as f:
        files = {"file": (asset_name, f, "application/vnd.android.package-archive")}
        data = {"access_token": TOKEN, "release_id": str(rid), "name": asset_name}
        r = S.post(f"{BASE}/repos/{USER}/{repo}/releases/{rid}/attach_files",
                   data=data, files=files, timeout=300)
        r.raise_for_status()
        a = r.json()
        print(f"  asset {asset_name} size={a.get('size')}")


for VER, CODE, note in VERSIONS:
    APK = os.path.join(BASE_DIR, f"7_com.yunlu.kongjian_{CODE}_{VER}.apk")
    if not os.path.exists(APK):
        raise SystemExit(f"release apk missing: {APK}")
    print(f"[{VER}] local sha256={sha(APK)}")

    ota_tag = f"v{VER}"
    ota_asset = f"yunlu-space-{VER}.apk"
    ota_body = (
        f"## v{VER} {note}\n"
        f"- versionCode {CODE} / versionName {VER}，沿用 release 证书签名"
    )
    ota = get_or_create("yunshen-ota", ota_tag, ota_body)
    upload("yunshen-ota", ota, ota_asset, APK)

    arch = get_or_create("yunshen-apks", ARCH_TAG, "2026-12-04 多应用历史版本归档集合。")
    arch_asset = f"7_com.yunlu.kongjian_{CODE}_{VER}.apk"
    upload("yunshen-apks", arch, arch_asset, APK)

print("DONE")
