prefs_read() {
    _pv=$(sed -n \
        -e 's/.*<string name="active_target">\(.*\)<\/string>.*/active=\1/p' \
        -e 's/.*<string name="cw_master">\(.*\)<\/string>.*/master=\1/p' \
        -e 's/.*<string name="cw_mode">\(.*\)<\/string>.*/mode=\1/p' "$PREFS" 2>/dev/null)
    PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""
    while IFS= read -r _pv_l; do
        case "$_pv_l" in
            active=*) PV_ACTIVE=${_pv_l#active=} ;;
            master=*) PV_MASTER=${_pv_l#master=} ;;
            mode=*) PV_MODE=${_pv_l#mode=} ;;
        esac
    done <<EOF
$_pv
EOF
}
