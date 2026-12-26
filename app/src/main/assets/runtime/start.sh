# This file is passed as a fixed argument to the installed Termux bash. No project text is interpolated.
set -euo pipefail
umask 077
port=$1
task=$2
worker=$3
[[ $port =~ ^[0-9]{4,5}$ ]]
IFS= read -r once
exec 3<>"/dev/tcp/127.0.0.1/$port"
printf '%s\n' "$once" >&3
unset once
exec 0<&3 1>&3 3>&-
exec 2>/dev/null
emit() { printf '{"type":"%s","text":"%s"}\n' "$1" "$2"; }
fail() { emit ERROR "$1"; exit 1; }
guest=(proot-distro login --isolated mobileworkbench --)
# Read exactly one request line before starting package changes, so an abandoned connection does no work.
if [[ $task == INSTALL_RUNTIME || $task == INSTALL_CLI ]]; then
    IFS= read -r request
    unset request
    if [[ $task == INSTALL_RUNTIME ]]; then
        export DEBIAN_FRONTEND=noninteractive
        emit STATUS 'Termux 패키지 목록 확인 중'
        apt-get update </dev/null >/dev/null || fail 'Termux 저장소에 접속하지 못했어요. 인터넷과 Termux 버전을 확인하세요.'
        emit STATUS 'PRoot 환경 설치 중'
        apt-get install -y -o Dpkg::Options::=--force-confold proot-distro </dev/null >/dev/null ||
            fail 'PRoot 설치 실패. Termux 패키지를 업데이트하고 다시 시도하세요.'
        if ! "${guest[@]}" /bin/true </dev/null >/dev/null; then
            emit STATUS 'Ubuntu 24.04 내려받는 중'
            if proot-distro install --help 2>&1 | grep -q -- '--name'; then
                proot-distro install --name mobileworkbench ubuntu:24.04 </dev/null >/dev/null ||
                    fail 'Ubuntu 설치 실패. 저장 공간과 이미지 저장소 연결을 확인하세요.'
            else
                proot-distro install --override-alias mobileworkbench ubuntu </dev/null >/dev/null ||
                    fail 'Ubuntu 설치 실패. 최신 Termux와 proot-distro가 필요해요.'
            fi
        fi
        emit STATUS 'Ubuntu에서 Python, Node.js, npm, Git 설치 중'
        "${guest[@]}" /bin/bash -ec '
            export DEBIAN_FRONTEND=noninteractive
            apt-get update
            apt-get install -y --no-install-recommends ca-certificates curl python3 nodejs npm git
            python3 --version && node --version && npm --version && git --version
        ' </dev/null >/dev/null || fail 'Ubuntu 개발 도구를 설치하지 못했어요. 네트워크와 남은 저장 공간을 확인하고 다시 시도하세요.'
        emit RESULT '개발 환경 설치와 실행 파일 확인 완료'
    else
        emit STATUS '공식 설치 프로그램으로 Claude Code 설치 중'
        "${guest[@]}" /bin/bash -ec '
            set -o pipefail
            curl -fsSL --proto "=https" --proto-redir "=https" https://claude.ai/install.sh | bash
            /root/.local/bin/claude --version
        ' </dev/null >/dev/null || fail '공식 CLI 설치 실패. Ubuntu 설치와 claude.ai 연결을 확인하세요.'
        emit RESULT '공식 Claude Code 실행 확인 완료'
    fi
    exit 0
fi
command -v proot-distro >/dev/null || fail '개발 환경을 먼저 설치하세요.'
"${guest[@]}" /usr/bin/python3 -I -u -c "$worker" || fail 'Ubuntu 실행 실패. Termux에서 설치 상태를 확인하세요.'
