set -euo pipefail

log=$(mktemp)
trap 'rm -f "$log"' EXIT
transient='(status code|HTTP[^ ]*|response:|got) (408|429|500|502|503|504)([^0-9]|$)|Too Many Requests|Connection (refused|reset|timed out)|Read timed out|UnknownHostException|SocketTimeoutException|Temporary failure in name resolution|Could not resolve host|Failed to connect to|Network is unreachable|Remote host terminated the handshake'

for attempt in 1 2 3 4; do
    if "$@" 2>&1 | tee "$log"; then
        exit 0
    else
        status=$?
    fi
    if (( attempt == 4 || status >= 128 )) ||
        grep -Eiq 'There were failing tests|tests completed, [1-9][0-9]* failed|Compilation failed|error: cannot find symbol|checksum verification failed' "$log" ||
        ! grep -Eiq "$transient" "$log"; then
        exit "$status"
    fi
    delay=$((15 * (1 << (attempt - 1)) + RANDOM % 10))
    echo "::warning::Transient network failure running ${1##*/}; retrying in ${delay}s ($((attempt + 1))/4)"
    sleep "$delay"
done
