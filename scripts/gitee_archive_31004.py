# -*- coding: utf-8 -*-
"""Gitee 归档镜像：yunshen-ota 按版本 tag 传包；yunshen-apks 并入当日存档 Release。"""
import hashlib, io, os, sys, requests

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

ENV_FILE = r"E:\workaddress\gitee-token.env"
APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31004_3.1.0.004.apk"

VER = "3.1.0.004"
CODE = 31004
OTA_TAG = f"v{VER}"
OTA_ASSET = f"yunlu-space-{VER}.apk"
ARCH_TAG = "apk-archive-2026-12-05"
ARCH_ASSET = f"7_com.yunlu.kongjian_{CODE}_{VER}.apk"

env = {}
for line in open(ENV_FILE, encoding="utf-8"):
    if "=" in line:
        k, v = line.strip().split("=", 1)
        env[k] = v
USER = env["GITEE_USER"]
TOKEN = env["GITEE_TOKEN"]
BASE = "https://gitee.com/api/v5"
S = requests.Session()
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
        print(f"  asset {asset_name} size={a.get('size')} url={a.get('browser_download_url') or a.get('url')}")


if not os.path.exists(APK):
    raise SystemExit(f"release apk missing: {APK}")
print(f"local sha256={sha(APK)}")

ota_body = (
    "## v3.1.0.004 隐私评分 / 快捷磁贴 / 桌面部件\n"
    "- 详情页隐私评分：危险权限、追踪 SDK、后台唤醒组件，0–100 分与等级明细\n"
    "- 下拉快捷磁贴一键进入清理；桌面部件展示本机存储概览\n"
    f"- versionCode {CODE} / versionName {VER}，沿用 release 证书签名"
)
ota = get_or_create("yunshen-ota", OTA_TAG, ota_body)
upload("yunshen-ota", ota, OTA_ASSET, APK)

arch = get_or_create("yunshen-apks", ARCH_TAG, "当日多应用历史版本归档集合。")
upload("yunshen-apks", arch, ARCH_ASSET, APK)

print("DONE")
