# -*- coding: utf-8 -*-
import io, sys, os, json, hashlib, subprocess, tempfile

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

KEY = r"C:\Users\Administrator\.ssh\yun.pem"
HOST = "59.110.105.227"
INBOX = "/www/wwwroot/updater/inbox"
VERSION_CODE = 31006
VERSION_NAME = "3.1.0.006"
PKG = "com.yunlu.kongjian"
LOCAL_APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31006_3.1.0.006.apk"
REMOTE_APK = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.apk"
REMOTE_JSON = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.json"

SIZE = os.path.getsize(LOCAL_APK)
SHA = hashlib.sha256(open(LOCAL_APK, "rb").read()).hexdigest()
print(f"local size={SIZE} sha256={SHA}")

sidecar = {
    "notes": "首启引导内主动拉起「读取应用使用记录」授权页，当场授予即可，无需事后进系统设置翻找；隐私评分、快捷磁贴、桌面部件沿用 3.1.0.005。",
    "force": False,
    "platform": "android",
    "name": "云麓空间",
    "summary": "本机应用管理与空间整理",
    "category": "工具",
    "tags": ["应用管理", "存储", "工具"],
    "signer": "0d16f4a40dd0c65320124f5341ecae6084c50cc60e9811c96aa8ff532498a05d",
}

# 临时 sidecar 文件，scp 上传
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

# 1. 上传 APK
run(["scp", "-i", KEY, "-o", "StrictHostKeyChecking=no", LOCAL_APK, f"root@{HOST}:{REMOTE_APK}"])
# 2. 上传 sidecar
run(["scp", "-i", KEY, "-o", "StrictHostKeyChecking=no", tmp_json, f"root@{HOST}:{REMOTE_JSON}"])
# 3. 刷新市场清单
run(ssh_base + ["python3", "/www/wwwroot/updater/scan.py"])
# 4. 核验 inbox 与清单条目
run(ssh_base + [f"ls -l {INBOX} | grep {PKG}_{VERSION_CODE}"])
run(ssh_base + [f"grep -o '{PKG}_{VERSION_CODE}_{VERSION_NAME}.apk' /www/wwwroot/updater/manifest.json | head -1"])
print("DONE")
