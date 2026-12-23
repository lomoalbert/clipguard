// 在应用进程定义,由 Shizuku 服务器在独立进程中实例化(shell/root 身份)。
package run.lomoalbert.droidshell.shizuku;

interface IShellService {

    // 事务码 16777114 为 Shizuku 服务器销毁 User Service 保留,勿改勿复用
    void destroy() = 16777114;

    // 执行 shell 命令(sh -c,stderr 并入 stdout),返回 "exit=<code>\n<输出>"
    String exec(String command) = 1;
}