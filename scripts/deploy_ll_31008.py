# -*- coding: utf-8 -*-
import io, sys, os, json, paramiko, hashlib

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

PROPS = r"E:\workaddress\20261201-09\17重生之满级暴击\tools\deploy.local.properties"
pwd = ""
for line in open(PROPS, encoding="utf-8"):
    if line.startswith("UPDATER_PWD="):
        pwd = line.strip().split("=", 1)[1]

HOST, USER, BASE = "206.187.214.190", "root", "/www/wwwroot/yunlu"
LOCAL_APK = r"E:\new-address\9-云麓空间\release\7_com.yunlu.kongjian_31008_3.1.0.008.apk"
REMOTE_APK = f"{BASE}/yunlu-space-3.1.0.008.apk"
REMOTE_JSON = f"{BASE}/version.json"
LOCAL_GEN = r"E:\new-address\9-云麓空间\work\_gen_index.py"

SIZE = os.path.getsize(LOCAL_APK)
SHA = hashlib.sha256(open(LOCAL_APK, "rb").read()).hexdigest()

manifest = {
    "versionCode": 31008,
    "versionName": "3.1.0.008",
    "apk": "yunlu-space-3.1.0.008.apk",
    "size": SIZE,
    "sha256": SHA,
    "channel": "stable",
    "rollout": 100,
    "critical": False,
    "mirror": [
        "https://lizyi.asia/yunlu2",
        "https://github.com/180lisilence/yunlu-room/releases/download/v3.1.0.008",
    ],
    "note": "3.1.0.008：重复文件三层检测（大小分桶→头部哈希预筛→内容指纹确认）；Shizuku 批量冻结/解冻规则，跳过自身/桌面/核心系统组件并区分成功与 ROM 拒绝；隐私评分补充后台占比、被拒重试、闲置后台活动等可解释信号；应用列表导出/导入与换机比对；高级筛选、90 天归档建议、自启识别、追踪器原生库扫描、权限分组、无线 ADB 配对引导；宽屏列表-详情双栏；统一操作结果归类。数据全部留在本机，仅更新检查联网。",
}

c = paramiko.SSHClient()
c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
c.connect(HOST, 22, USER, pwd, timeout=12)
sftp = c.open_sftp()

part = REMOTE_APK + ".part"
sftp.put(LOCAL_APK, part)
print("remote part size:", c.exec_command(f"stat -c %s {part}")[1].read().decode().strip())
c.exec_command(f"mv {part} {REMOTE_APK}")[1].read()

with sftp.open(REMOTE_JSON, "w") as f:
    f.write(json.dumps(manifest, ensure_ascii=False, indent=2))
print("manifest written")

sftp.put(LOCAL_GEN, f"{BASE}/_gen_index.py")
_, out, err = c.exec_command(f"python3 {BASE}/_gen_index.py")
print(out.read().decode())
e = err.read().decode()
if e:
    print("STDERR:", e)
c.exec_command(f"rm -f {BASE}/_gen_index.py")

sftp.close()
_, out, _ = c.exec_command(f"cat {REMOTE_JSON}")
print(out.read().decode())
c.close()
print("DONE")
