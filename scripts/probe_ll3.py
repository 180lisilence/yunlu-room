# -*- coding: utf-8 -*-
import paramiko, sys
HOST="206.187.214.190"; USER="root"; PWD=sys.argv[1]
c=paramiko.SSHClient(); c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
c.connect(HOST,22,USER,PWD,timeout=12)
cmd='ls -la /www/wwwroot/yunlu/site/ 2>/dev/null; echo ---HEAD---; head -20 /www/wwwroot/yunlu/index.html; echo ---SCRIPT---; ls /www/wwwroot/yunlu/*.py 2>/dev/null'
i,o,e=c.exec_command(cmd); print(o.read().decode()); print(e.read().decode())
c.close()
