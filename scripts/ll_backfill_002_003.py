# -*- coding: utf-8 -*-
import io, sys, os, paramiko

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

PROPS = r"E:\new-address\17重生之满级暴击\tools\deploy.local.properties"
pwd = ""
for line in open(PROPS, encoding="utf-8"):
    if line.startswith("UPDATER_PWD="):
        pwd = line.strip().split("=", 1)[1]

HOST, USER, BASE = "206.187.214.190", "root", "/www/wwwroot/yunlu"
LOCAL_DIR = r"E:\new-address\9-云麓空间\release"

# (versionCode, versionName, remote mtime)
VERSIONS = [
    (31002, "3.1.0.002", "2026-12-04 02:22:16"),
    (31003, "3.1.0.003", "2026-12-04 15:53:06"),
]
LOCAL_GEN = r"E:\new-address\9-云麓空间\work\_gen_index.py"

c = paramiko.SSHClient()
c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
c.connect(HOST, 22, USER, pwd, timeout=12)
sftp = c.open_sftp()

for CODE, VER, mtime in VERSIONS:
    local_apk = os.path.join(LOCAL_DIR, f"7_com.yunlu.kongjian_{CODE}_{VER}.apk")
    remote_apk = f"{BASE}/yunlu-space-{VER}.apk"
    part = remote_apk + ".part"
    sftp.put(local_apk, part)
    c.exec_command(f"mv {part} {remote_apk}")[1].read()
    c.exec_command(f"touch -d '{mtime}' {remote_apk}")[1].read()
    _, out, _ = c.exec_command(f"stat -c '%s %y' {remote_apk}")
    print(f"[{VER}] {out.read().decode().strip()}")

# rebuild index
sftp.put(LOCAL_GEN, f"{BASE}/_gen_index.py")
_, out, err = c.exec_command(f"python3 {BASE}/_gen_index.py")
print("index:", out.read().decode().strip())
e = err.read().decode()
if e:
    print("STDERR:", e)
c.exec_command(f"rm -f {BASE}/_gen_index.py")

_, out, _ = c.exec_command(f"grep -E '3.1.0.00[23]' {BASE}/index.html | grep -o 'yunlu-space-3.1.0.00[23].apk'")
print("index entries:", out.read().decode().strip())

sftp.close()
c.close()
print("DONE")
