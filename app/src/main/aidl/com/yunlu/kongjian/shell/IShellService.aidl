package com.yunlu.kongjian.shell;

/** Runs inside the Shizuku process (shell/root uid) on behalf of this app. */
interface IShellService {
    /** Executes [command] via `sh -c` and returns combined stdout+stderr. */
    String exec(String command);
}
