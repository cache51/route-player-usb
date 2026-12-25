#!/bin/zsh
cd -- "${0:A:h}" || exit 2
export PATH="/opt/homebrew/bin:/usr/local/bin:$HOME/Library/Android/sdk/platform-tools:$PATH"
if (( $# == 0 )); then
    read -r "source_file?Drag the local FLAC here and press Return. "
    source_file=${source_file% }
    set -- "${(Q)source_file}"
fi
python3 tools/usb_compare_devices.py "$@"
result=$?
if [[ -t 0 ]]; then
    read -r "?Press Return to close. "
fi
exit "$result"
