# -*- coding: utf-8 -*-
import io, sys, os, json, hashlib, subprocess, tempfile

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

KEY = r"C:\Users\Administrator\.ssh\yun.pem"
HOST = "59.110.105.227"
INBOX = "/www/wwwroot/updater/inbox"
VERSION_CODE = 31008
VERSION_NAME = "3.1.0.008"
PKG = "com.yunlu.kongjian"
LOCAL_APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31008_3.1.0.008.apk"
REMOTE_APK = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.apk"
REMOTE_JSON = f"{INBOX}/7_{PKG}_{VERSION_CODE}_{VERSION_NAME}.json"

SIZE = os.path.getsize(LOCAL_APK)
SHA = hashlib.sha256(open(LOCAL_APK, "rb").read()).hexdigest()
print(f"local size={SIZE} sha256={SHA}")

sidecar = {
    "notes": "重复文件三层检测（大小分桶→头部哈希预筛→内容指纹确认）；Shizuku 批量冻结/解冻规则，跳过自身/桌面/核心系统组件并区分成功与 ROM 拒绝；隐私评分补充后台占比、被拒重试、闲置后台活动等可解释信号；应用列表导出/导入与换机比对；高级筛选、90 天归档建议、自启识别、追踪器原生库扫描、权限分组、无线 ADB 配对引导；宽屏列表-详情双栏。数据全部留在本机，仅更新检查联网。",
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
