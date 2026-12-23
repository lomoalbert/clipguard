# Shizuku User Service 由 Shizuku 服务器按类名反射加载,
# 混淆/裁剪会导致其无法实例化,必须保留。
-keep class run.lomoalbert.droidshell.shizuku.ShellService { *; }