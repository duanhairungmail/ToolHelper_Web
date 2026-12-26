#!/bin/bash
# YDY-2025060001 适配脚本。仅供已审核的主机，未授权时不加载。每个阶段在独立进程中执行。
set -Eeuo pipefail
trap 'printf "line=%d\n" "$LINENO" >&3' ERR
IFS= read -r elevation
exec </dev/null
privileged() {
    if [[ -n $elevation ]]; then
        printf '%s\n' "$elevation" | sudo -k -S -p '' -- "$@"
    else
        sudo -n -- "$@"
    fi
}
umask 077
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
unset BASH_ENV CDPATH
[[ $# == 10 && $EUID != 0 ]]
installation=$9
phase=$1 digest=$2 version=$3 mode=$4 meter=$5 cable=$6 hz=$7 platform=$8
[[ $digest == dfbeff41a967783af315b7d5bf4b932dc9fe66b17773441fd9f9d0da76e92b0a && $version == YDY-2025060001 ]]
work=$(pwd -P)
share=/data/usershare
[[ $work =~ ^/data/usershare/\.toolhelper-[a-f0-9-]{36}$ && -O $work && $(readlink -e "$share") == "$share" ]]
root=$share/firestation
receipt=$share/.toolhelper-station.receipt
manifest=$share/.toolhelper-station.files
backup=$share/backup-${work##*.toolhelper-}
user=$(id -un)
[[ $user =~ ^[a-z_][a-z0-9_-]*$ ]]
db=$root/db/opengauss
desktop=$(xdg-user-dir DESKTOP)
[[ -d $desktop && $(readlink -e "$desktop") == "$HOME/"* ]]
units=(opengauss.service StationServerService.service)
targets=(/etc/systemd/system/opengauss.service
         /etc/systemd/system/StationServerService.service /etc/xdg/autostart/stationclient_auto.desktop "$desktop/stationclient.desktop")
absent() { [[ ! -e $1 && ! -L $1 ]]; }
same_tree() {
    [[ -d $root && -O $root && $(readlink -e "$root") == "$root" && $(cat "$root/VERSION") == "$version" ]]
    [[ ! -L $root/VERSION && -O $receipt && ! -L $receipt && $(cat "$receipt") == "$digest $installation" ]]
    [[ -O $manifest && ! -L $manifest ]]
    { stat -c '%d:%i:%u' "$root"; sha256sum -- "${targets[@]}"; } | cmp -s - "$manifest"
    for u in "${units[@]}"; do
        [[ $(systemctl show "$u" --property=FragmentPath --value) == "/etc/systemd/system/$u" ]]
        [[ -z $(systemctl show "$u" --property=DropInPaths --value) ]]
    done
    # 避免穿越嵌套挂载。发现外部数据或失去完整视图时中止。
    local mounts
    mounts=$(findmnt -rn -o TARGET)
    if grep -Eq '^/data/usershare/firestation(/|$)' <<< "$mounts"; then exit 18; fi
    [[ $(readlink -e "$db/data/single_node") == "$db/data/single_node" ]]
    [[ $(readlink -e "$root/emqx/data") == "$root/emqx/data" ]]
}
ports_free() {
    local sockets
    sockets=$(ss -H -lnt)
    ! grep -Eq ':(8088|5432|1883)[[:space:]]' <<< "$sockets"
}
no_clients() {
    local list
    list=$(ps -eo comm=)
    ! grep -Fxq station_client <<< "$list"
}
stopped() {
    local u list state
    same_tree
    no_clients
    ports_free
    for u in "${units[@]}"; do
        state=$(systemctl show "$u" --property=ActiveState --value)
        [[ $state == inactive ]]
    done
    list=$(ps -eo comm=)
    if grep -Exq 'gaussdb|beam\.smp' <<< "$list"; then exit 20; fi
    list=$(ps -eo args=)
    if grep -q '[f]iresys-station.jar' <<< "$list"; then exit 21; fi
}
clean_target() {
    absent "$root"
    absent "$receipt"
    absent "$manifest"
    absent /etc/init.d/StationServerService
    absent /etc/systemd/system/toolhelper-emqx.service
    if pgrep -x 'gaussdb|beam.smp|station_client'; then exit 22; fi
    for target in "${targets[@]}"; do absent "$target"; done
    for u in "${units[@]}"; do
        [[ $(systemctl show "$u" --property=LoadState --value) == not-found ]]
    done
    ports_free
}
install_unit() {
    local name=$1 sub=$2 start=$3
    local file=/etc/systemd/system/$name.service
    absent "$file"
    printf '%s\n' '[Unit]' "Description=ToolHelper $name" 'After=network.target opengauss.service' 'Requires=opengauss.service' '[Service]' 'SuccessExitStatus=143' \
        "User=$user" "WorkingDirectory=$root/$sub" "ExecStart=$start" 'Restart=on-failure' \
        'TimeoutStopSec=180' '[Install]' 'WantedBy=multi-user.target' > "$work/$name.unit"
    privileged install -m 0644 "$work/$name.unit" "$file"
    rm -- "$work/$name.unit"
}
case "$phase" in
check)
    privileged true
    if [[ $mode == smoke || $mode == current ]]; then
        clean_target
        # 原厂初始化工具需要进程参数，先核实普通用户之间的进程隔离。
        opts=$(findmnt -T /proc -no OPTIONS)
        [[ ${10} == dedicated || ,$opts, == *,hidepid=2,* || ,$opts, == *,hidepid=invisible,* ]]
        [[ $meter$cable$hz =~ ^[01]{3}$ ]]
        [[ -z $platform || $platform == shenhong || $platform == shenhong_nanrui ]]
        [[ $mode == smoke || ( $meter$cable$hz == 000 && -z $platform ) ]]
    else
        [[ $mode == keep || $mode == backup || $mode == purge ]]
        same_tree
        no_clients
        absent "$backup"
    fi
    ;;
extract)
    clean_target
    echo "$digest  package.zip" | sha256sum -c --status -
    unzip -q -n package.zip
    [[ -d firestation && ! -L firestation && $(cat firestation/VERSION) == "$version" ]]
    [[ -O firestation && $work == "$share/.toolhelper-$installation" ]]
    chmod 700 firestation
    stat -c '%d:%i:%u' firestation > extracted.id
    mv -T -n firestation "$root"
    absent firestation
    ;;
permissions)
    # 仅处理本次解压的原目录，拒绝嵌套挂载、链接及非本用户的文件。
    [[ $work == "$share/.toolhelper-$installation" && -f extracted.id && -O extracted.id && ! -L extracted.id ]]
    [[ -d $root && -O $root && $(readlink -e "$root") == "$root" ]]
    stat -c '%d:%i:%u' "$root" | cmp -s - extracted.id
    absent "$receipt"
    absent "$manifest"
    mounts=$(findmnt -rn -o TARGET)
    if grep -Eq '^/data/usershare/firestation(/|$)' <<< "$mounts"; then exit 18; fi
    opts=$(findmnt -n -T "$root" -o OPTIONS)
    [[ -n $opts && ,$opts, != *,noexec,* ]]
    cd "$root"
    unsafe=$(find . -xdev \( ! -uid "$EUID" -o ! \( -type f -o -type d \) -o \( -type f -links +1 \) \) -print -quit)
    [[ -z $unsafe && $(cat VERSION) == "$version" ]]
    chmod -R go-w .
    chmod +x -R /data/usershare/firestation
    for item in install.sh station/jre/bin/java client/station_client emqx/bin/emqx; do
        [[ -f $item && -x $item ]]
    done
    ;;
configure)
    cd "$root"
    [[ $(pwd -P) == "$root" && -O . && $(cat VERSION) == "$version" ]]
    stat -c '%d:%i:%u' . | cmp -s - "$work/extracted.id"
    [[ $mode == smoke ]] && app=火灾极早期预警系统 || app=剩余电流预警系统
    flags=(false true)
    sed "s/_CLIENT_MODEL_/$mode/g;s/_smoke_cable_/${flags[cable]}/g;s/_alarmio_hz_/${flags[hz]}/g;s/_upload_server_type_/$platform/g" configs/application_temp.yml > station/application.yml
    sed "s/_APP_NAME_/$app/g;s/_CLIENT_MODEL_/$mode/g;s/_METER_FLAG_/$meter/g;s/_CABLE_FLAG_/$cable/g;s/_HZ_FLAG_/$hz/g" configs/config_temp.json > client/config.json
    for item in stationclient stationclient_auto; do
        sed "s/_appname_/$app/g" "configs/${item}_temp.desktop" > "client/$item.desktop"
    done
    mkdir "$db"
    unzip -q -n db/openGauss-Server-6.0.1-CentOS7-x86_64.zip -d "$db"
    find "$db/bin" "$db/simpleInstall" -type f -exec chmod u+x {} +
    ;;
install)
    cd "$root"
    [[ -O . && $(pwd -P) == "$root" && $(cat VERSION) == "$version" ]]
    # 只读取原稿固定位置的密文数据，不 source/eval 包内脚本。
    echo 'c4bcb5c921b65bd4cdf61bc3b2d7fbd9402d870269302961932c7d3ef9b099aa  install.sh' | sha256sum -c --status -
    parameter() {
        local token value
        token=$(sed -n "${1}p" install.sh | cut -d'"' -f2)
        [[ $token =~ ^[A-Za-z0-9+/=]+$ ]]
        value=$(station/jre/bin/java -cp station/firesys-station.jar com.amtf.firesys.config.JasyptEncryptorConfig dec "$token")
        [[ -n $value && $value != error && $value != *$'\n'* ]]
        printf '%s' "$value"
    }
    role=$(parameter 24)
    secret=$(parameter 25)
    admin1=$(parameter 26)
    adminKey=$(parameter 27)
    admin2=$(parameter 28)
    [[ $role =~ ^[a-zA-Z_][a-zA-Z0-9_]*$ && $secret != *"'"* && $secret != *'\'* ]]
    export GAUSSHOME="$db" GS_CLUSTER_NAME=dbCluster PATH="$db/bin:$PATH" LD_LIBRARY_PATH="$db/lib"
    for lib in readline:8:6 ncurses:6:5 tinfo:6:5; do
        IFS=: read -r name current required <<< "$lib"
        ln -s "/usr/lib/x86_64-linux-gnu/lib$name.so.$current" "$db/lib/lib$name.so.$required"
    done
    mkdir -p "$db/data"
    gs_initdb -w "$secret" -D "$db/data/single_node" --nodename sgnode --locale=en_US.UTF-8
    sed "s/_username_/$user/g" configs/opengauss_temp.service > db/opengauss.service
    absent "${targets[0]}"
    privileged install -m 0644 db/opengauss.service "${targets[0]}"
    install_unit StationServerService station "$root/station/jre/bin/java -jar firesys-station.jar"
    privileged systemctl daemon-reload
    privileged systemctl enable "${units[@]}"
    privileged systemctl start opengauss
    printf "CREATE USER %s WITH PASSWORD '%s';\nGRANT ALL PRIVILEGES TO %s;\nCREATE DATABASE firesys_station;\n" "$role" "$secret" "$role" | gsql -v ON_ERROR_STOP=1 -d postgres
    # 仅适配该包的新建空库。修正标识符、漏写的逗号以及不存在的旧索引和旧任务。
    echo '1bc63fa004c97fbfb31f682178905d3620defc1eec46ad2b7bd2fd0477c43f72  db/firesys_station_gauss.sql' | sha256sum -c --status -
    sed -e '4414,4417s/\x60//g' -e "4416s/' '/','/" -e '7134s/^drop index /drop index if exists /' \
        -e '7359,7361d' db/firesys_station_gauss.sql > db/verified.sql
    gsql -v ON_ERROR_STOP=1 -U "$role" -W "$secret" -d firesys_station -q -f db/verified.sql
    [[ $(gsql -At -d firesys_station -c "select count(*) from pg_tables where schemaname='public';") == 60 ]]
    [[ $(gsql -At -d firesys_station -c "select count(*) from pg_job where job_id in (100,101,102);") == 3 ]]
    unset LD_LIBRARY_PATH
    # 首次初始化后由站端接管 MQTT，避免两个服务争用同一节点。
    emqx/bin/emqx start
    for i in {1..60}; do emqx/bin/emqx_ctl status && break; sleep 2; done
    emqx/bin/emqx_ctl status
    emqx/bin/emqx_ctl admins add "$admin1" "$adminKey"
    emqx/bin/emqx_ctl admins add "$admin2" "$adminKey"
    privileged systemctl start StationServerService
    absent "${targets[2]}"
    absent "${targets[3]}"
    privileged install -m 0644 client/stationclient_auto.desktop "${targets[2]}"
    install -m 0700 client/stationclient.desktop "${targets[3]}"
    ;;
verify)
    for u in "${units[@]}"; do systemctl is-active --quiet "$u"; systemctl is-enabled --quiet "$u"; done
    for port in 5432 1883 8088; do
        for i in {1..60}; do if (echo >/dev/tcp/127.0.0.1/"$port") 2>/dev/null; then break; fi; sleep 2; done
        (echo >/dev/tcp/127.0.0.1/"$port")
    done
    for u in "${units[@]}"; do systemctl is-active --quiet "$u"; done
    for i in {1..90}; do
        broker=$(pgrep -u "$user" -x beam.smp || true)
        if [[ $broker =~ ^[0-9]+$ ]] && grep -Fq '/StationServerService.service' "/proc/$broker/cgroup" &&
            ss -H -lntp 'sport = :1883' | grep -Fq "pid=$broker,"; then break; fi
        sleep 2
    done
    [[ $broker =~ ^[0-9]+$ ]]
    grep -Fq '/StationServerService.service' "/proc/$broker/cgroup"
    ss -H -lntp 'sport = :1883' | grep -Fq "pid=$broker,"
    for pair in 'opengauss 5432' 'StationServerService 8088'; do
        read -r service port <<< "$pair"
        pid=$(systemctl show "$service" -p MainPID --value)
        ss -H -lntp "sport = :$port" | grep -Fq "pid=$pid,"
    done
    set -C
    { stat -c '%d:%i:%u' "$root"; sha256sum -- "${targets[@]}"; } > "$manifest"
    printf '%s %s\n' "$digest" "${work##*.toolhelper-}" > "$receipt"
    ;;
stop)
    same_tree
    no_clients
    privileged systemctl stop StationServerService
    privileged systemctl stop opengauss
    ;;
stopped)
    stopped; sleep 3; stopped
    ;;
backup)
    stopped
    mkdir -m 700 "$backup"
    tar --one-file-system -C "$share" -cpf "$backup/station.tar" firestation
    sha256sum "$backup/station.tar" > "$backup/archive.sha256"
    ;;
restore_check)
    stopped
    sha256sum -c --status "$backup/archive.sha256"
    mkdir "$backup/restore"
    tar -C "$backup/restore" -xpf "$backup/station.tar"
    diff --no-dereference -qr "$root" "$backup/restore/firestation"
    [[ -s $backup/restore/firestation/db/opengauss/data/single_node/global/pg_control ]]
    ;;
uninstall)
    stopped
    case "$mode" in
        keep) mkdir -m 700 "$backup" ;;
        backup)
            sha256sum -c --status "$backup/archive.sha256"
            diff --no-dereference -qr "$root" "$backup/restore/firestation"
            ;;
        purge) ;;
        *) exit 31 ;;
    esac
    privileged systemctl disable "${units[@]}"
    stopped
    privileged rm -- "${targets[@]:0:3}"
    rm -- "${targets[3]}"
    privileged systemctl daemon-reload
    if [[ $mode == keep ]]; then mv -T "$root" "$backup/firestation"
    else rm -r --one-file-system -- "$root"; fi
    rm -- "$receipt" "$manifest"
    ;;
removed)
    absent "$root"
    absent "$receipt"
    for target in "${targets[@]}"; do absent "$target"; done
    if [[ $mode == keep ]]; then [[ -d $backup/firestation/db/opengauss/data/single_node ]]; fi
    if [[ $mode == backup ]]; then sha256sum -c --status "$backup/archive.sha256"; fi
    ports_free
    ;;
*) exit 32 ;;
esac
printf 'ok:%s\n' "$phase" >&3
