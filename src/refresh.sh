#!/system/bin/sh
# 刷新模块列表里显示的 description（运行中 · IP:端口）。
#
# ⛔ 这不是守护进程，不会循环。调用时机只有三个：
#   1) service.sh start 之后（启动完刷一次）
#   2) action.sh 里手动刷（点「操作」按钮 / sh action.sh refresh）
#   3) WiFi 变化后用户想更新显示（同上）
# 老版本的 control.sh 每 30 秒无条件重算一遍 IP 再写 module.prop，
# 那是「为了列表好看」付出整夜掉电的代价 —— 不值。

MODDIR="${AG2A_REFRESH_MODDIR:-$(dirname "$(readlink -f "$0")")}"
case "$MODDIR" in
    '' | / | /data | /data/adb | /sdcard | /storage* | /system* | /data/local/tmp)
        MODDIR=$(dirname "$(readlink -f "$0")") ;;
esac
. "$MODDIR/lib.sh"
ag2a_tz_shell      # 启动时刻要按本地时间显示，别被调用方的坏 TZ 传染

WORK=$(ag2a_data_dir)
IP=""

# ---- 状态 ----
if [ -f "$MODDIR/disable" ]; then
    ST="已停用（模块被关闭）"
elif [ ! -f "$(ag2a_bin)" ]; then
    ST="缺少二进制"
elif [ ! -f "$MODDIR/lib/$AG2A_LD_NAME" ]; then
    ST="缺少 loader"
elif ag2a_running; then
    ST="运行中"
    IP=$(wlan_ip)
    [ -n "$IP" ] || IP=127.0.0.1     # 拿不到局域网 IP 也要给个能点的地址
    _run=1
else
    ST="未运行"
    # 起不来的原因就写在 run.log 里（watchdog 把网关的 stdout/stderr 直接重定向进去）。
    # 摘要进说明行，管理器列表里不用开终端就能看到为什么没起来。
    # 跳过看门狗的「退出/重拉」行和我们自己 [diag] 的框线行 —— 它们只说重试了，
    # 不说为什么；滤掉之后最后一行就是网关自己的报错。
    _last=$(tail -n 40 "$WORK/run.log" 2>/dev/null | grep -v -e '\[watchdog\]' -e '\[diag\]' | grep -v '^[[:space:]]*$' | tail -n 1 | tr -d '\r')
    _last=$(printf '%s' "$_last" | cut -c1-56)
fi
PORT=$(ag2a_get_port)
[ -n "$PORT" ] || PORT=${AG2A_DEFAULT_PORT:-3065}
# 未运行时 IP 为空，直接拼会得到「未运行 · :3065」这种缺主机的地址
if [ -n "$IP" ]; then
    ST="$ST · $IP:$PORT"
else
    ST="$ST · 端口 $PORT"
fi
# 点「执行」重启后管理器会**自己退回列表**（APatch 的 ExecuteAPMActionScreen 成功即
# popBackStack，脚本控制不了），所以结果只能看这一行：把启动时刻写进来，时间变了就是重启成功。
# ⚠ 时刻取**网关进程自己的启动时间**（date -r /proc/<pid>），不是「本次刷新的时间」：
#   刷新可能被延后、重复执行，取刷新时刻会让「没重启」也显示成刚启动。
[ -n "$_run" ] && {
    _gp=$(ag2a_pids | head -n1)
    _t0=$(date -r "/proc/$_gp" '+%m-%d %H:%M' 2>/dev/null)
    [ -n "$_t0" ] || _t0=$(date '+%m-%d %H:%M')
    # 运行体版本：自动更新只换 rt/bin，不改 module.prop 的版本号，
    # 不加这一段的话列表里永远看不出运行体已经升级到哪个上游版本。
    _upv=$(tr -d ' \r\n' < "$WORK/upstream.version" 2>/dev/null)
    [ -n "$_upv" ] && ST="$ST · ${_upv#v}"
    ST="$ST · $_t0 启动"
}
case "$ST" in
    *停用* | *缺少*) : ;;
    *) ST="$ST ｜ 执行=重启进程" ;;
esac
[ -n "$_last" ] && ST="$ST ｜ 最近: $_last"

# ---- 写 module.prop（只写这一行，写临时文件再 mv；不用 sed -i，某些挂载点会静默失败） ----
_mp="$MODDIR/module.prop"
_have=0
grep -q '^description=' "$_mp" 2>/dev/null && _have=1
if [ ! -w "$_mp" ] && [ "$(id -u 2>/dev/null)" != "0" ]; then
    echo "module.prop 不可写，跳过" >&2
    exit 1
fi
# 并发保护：刷新点有六处会重叠（service.sh 启动收尾 / 后台 sleep 3 刷 / 看门狗重拉 /
# action.sh / updater.sh / customize.sh）。以前临时文件名写死成 module.prop.tmp，
# 两路同时截断同一个文件，就能把半截内容 mv 成 module.prop —— 丢掉 id=/versionCode=
# 管理器直接判模块无效，用户只能重装。现在：锁目录 + $$ 后缀 + 留一份 .bak。
_lock="$MODDIR/.refresh.lock"
if ! mkdir "$_lock" 2>/dev/null; then
    # 锁存在超过 1 分钟 = 上一次被 KILL 残留，接管（正常刷新只跑几十毫秒）
    [ -n "$(find "$_lock" -maxdepth 0 -mmin +1 2>/dev/null)" ] && rmdir "$_lock" 2>/dev/null
    mkdir "$_lock" 2>/dev/null || exit 0      # 另一个刷新正在进行，让它写
fi
trap 'rmdir "$_lock" 2>/dev/null' EXIT INT TERM HUP
_desc_fail() {
    echo "$(date '+%m-%d %H:%M') 写 module.prop 失败（$ST）" >> "$WORK/desc.log" 2>/dev/null
    exit 1
}
if [ "$_have" = "1" ]; then
    _tmp="$_mp.tmp.$$"
    # grep 必须单独判：`{ grep …; printf …; } > tmp` 的组退出码取最后一条 printf，
    # grep 读失败也会被当成成功，把 module.prop 写成只剩一行 description。
    grep -v '^description=' "$_mp" > "$_tmp" 2>/dev/null || { rm -f "$_tmp"; _desc_fail; }
    printf 'description=%s\n' "$ST" >> "$_tmp" 2>/dev/null || { rm -f "$_tmp"; _desc_fail; }
    cp -f "$_mp" "$_mp.bak" 2>/dev/null
    if mv -f "$_tmp" "$_mp" 2>/dev/null; then
        chmod 0644 "$_mp" 2>/dev/null
    else
        rm -f "$_tmp" 2>/dev/null
        _desc_fail
    fi
else
    printf 'description=%s\n' "$ST" >> "$_mp" 2>/dev/null || _desc_fail
fi

[ "$1" = "quiet" ] || printf '%s\n' "$ST"
exit 0
