# -*- coding: utf-8 -*-
import paramiko, sys

HOST = "206.187.214.190"
USER = "root"
PWD = sys.argv[1]

c = paramiko.SSHClient()
c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
c.connect(HOST, 22, USER, PWD, timeout=12)
cmd = (
    'find /www /var/www /usr/share/nginx -maxdepth 4 -type d -iname "*yunlu*" 2>/dev/null; '
    'echo ---NGINX---; '
    'nginx -T 2>/dev/null | grep -nE "yunlu|root |alias |server_name" | head -40'
)
i, o, e = c.exec_command(cmd)
print(o.read().decode())
err = e.read().decode()
if err:
    print("ERR:", err)
c.close()
