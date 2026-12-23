# -*- coding: utf-8 -*-
import io, sys, os, json, hashlib, subprocess, tempfile

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

KEY = r"C:\Users\Administrator\.ssh\yun.pem"
HOST = "59.110.105.227"
INBOX = "/www/wwwroot/updater/inbox"
VERSION_CODE = 31011
VERSION_NAME = "3.1.0.011"
PKG = "com.yunlu.kongjian"
LOCAL_APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31011_3.1.0.011.apk"
REMOTE_APK = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.apk"
REMOTE_JSON = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.json"

SIZE = os.path.getsize(LOCAL_APK)
SHA = hashlib.sha256(open(LOCAL_APK, "rb").read()).hexdigest()
print(f"local size={SIZE} sha256={SHA}")

sidecar = {
    "notes": "应用列表页搜索栏下方新增「多选」入口按钮，点击直接进入批量选择模式（不再需要长按条目），点选即可勾选多个应用，顶部出现批量操作栏可全选、提取 APK、分享、停用、静默卸载；再次点击「退出多选」或批量栏关闭按钮即退出多选并清空选择。数据全部留在本机，仅更新检查联网。",
    "force": False,
    "platform": "android",
    "name": "云麓空间",
    "summary": "本机应用管理与空间整理",
    "category": "工具",
    "tags": ["应用管理", "存储", "工具"],
    "signer": "0d16f4a40dd0c65320124f5341ecae6084c50cc60e9811c96aa8ff532498a05d",
}

tmp_json = os.path.join(tempfile.gettempdir(), "yunlu_sidecar.json")
with open(tmp_json, "w", encoding="utf-8") as f:
    json.dump(sidecar, f, ensure_ascii=False, indent=2)

def run(cmd):
    print("+", " ".join(cmd))
    p = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if p.stdout.strip(): print(p.stdout.strip())
    if p.stderr.strip(): print("STDERR:", p.stderr.strip())
    return p.returncode

ssh_base = ["ssh", "-i", KEY, "-o", "StrictHostKeyChecking=no", "-o", "ConnectTimeout=15", f"root@{HOST}"]

run(["scp", "-i", KEY, "-o", "StrictHostKeyChecking=no", LOCAL_APK, f"root@{HOST}:{REMOTE_APK}"])
run(["scp", "-i", KEY, "-o", "StrictHostKeyChecking=no", tmp_json, f"root@{HOST}:{REMOTE_JSON}"])
run(ssh_base + ["python3", "/www/wwwroot/updater/scan.py"])
run(ssh_base + [f"ls -l {INBOX} | grep {PKG}_{VERSION_CODE}"])
run(ssh_base + [f"grep -o '{PKG}_{VERSION_CODE}_{VERSION_NAME}.apk' /www/wwwroot/updater/manifest.json | head -1"])
print("DONE")
