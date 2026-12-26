set -euo pipefail

retry="$(dirname "$0")/retry-network.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
export calls="$dir/calls"

sleep() { echo "$1" >> "$calls"; }
export -f sleep

check() {
    local status=0
    : > "$calls"
    bash "$retry" bash -c '
        if [[ -s "$calls" && "$2" == recover ]]; then exit 0; fi
        echo "$1" >&2
        exit 17
    ' _ "$1" "$2" > "$dir/output" || status=$?
    if [[ $status != "$3" || $(wc -l < "$calls") -ne $4 ]]; then
        cat "$dir/output" >&2
        exit 1
    fi
}

check 'Received status code 429 from server: Too Many Requests' recover 0 1
check 'java.net.ConnectException: Connection refused (connect failed)' recover 0 1
check 'HTTP/2 503' persistent 17 3
awk '($1 < 15 * 2^(NR-1)) || ($1 >= 15 * 2^(NR-1) + 10) { exit 1 }' "$calls"
check 'Received status code 403 from server' persistent 17 0
check 'Compilation failed' persistent 17 0
check 'Connection reset; 10 tests completed, 2 failed' persistent 17 0
check 'There were failing tests: Read timed out' persistent 17 0
check 'checksum verification failed' persistent 17 0
echo 'Network retry checks passed'
