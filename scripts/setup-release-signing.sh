#!/usr/bin/env bash
# 生成 Timeline Plus 的发布签名密钥，写出本机用的 release-signing/release.env，
# 可选地把同样的信息配置成 GitHub 仓库的 Actions secrets。
#
# 用法：scripts/setup-release-signing.sh [--github 所有者/仓库]
# 需要 JDK 的 keytool；配置 secrets 还需要已登录的 GitHub CLI（gh auth login）。
# 已有 release-signing/ 时不会覆盖。密钥丢失后无法再给已发布的版本出升级包，请自行备份。
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
dir="$root/release-signing"
store="$dir/timelineplus-release.p12"
alias_name="timelineplus"
repo=""
if [ "${1:-}" = "--github" ]; then
  repo="${2:?usage: $0 [--github owner/repo]}"
fi

if [ -e "$dir" ]; then
  echo "release-signing/ already exists, not overwriting" >&2
  exit 1
fi
command -v keytool >/dev/null || { echo "keytool not found (install a JDK)" >&2; exit 1; }

read -r -s -p "Keystore password (min 6 chars): " password; echo
read -r -s -p "Repeat: " again; echo
[ "$password" = "$again" ] || { echo "passwords differ" >&2; exit 1; }
[ ${#password} -ge 6 ] || { echo "password too short" >&2; exit 1; }

mkdir -m 700 "$dir"
keytool -genkeypair -storetype PKCS12 -keystore "$store" -alias "$alias_name" \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Timeline Plus" \
  -storepass "$password" -keypass "$password"

# PKCS12 的密钥密码与库密码相同
umask 077
cat > "$dir/release.env" <<ENV
# source 这个文件后执行 ./gradlew :xposed:assembleRelease
export RELEASE_STORE_FILE='$store'
export RELEASE_STORE_PASSWORD='$password'
export RELEASE_KEY_ALIAS='$alias_name'
export RELEASE_KEY_PASSWORD='$password'
ENV

cert=$(keytool -list -v -keystore "$store" -storepass "$password" -alias "$alias_name" \
  | sed -n 's/.*SHA256: //p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f')
echo "certificate SHA-256: $cert"

if [ -n "$repo" ]; then
  command -v gh >/dev/null || { echo "gh not found" >&2; exit 1; }
  base64 < "$store" | tr -d '\n' | gh secret set RELEASE_KEYSTORE_BASE64 --repo "$repo"
  printf %s "$password" | gh secret set RELEASE_STORE_PASSWORD --repo "$repo"
  printf %s "$password" | gh secret set RELEASE_KEY_PASSWORD --repo "$repo"
  printf %s "$alias_name" | gh secret set RELEASE_KEY_ALIAS --repo "$repo"
  printf %s "$cert" | gh secret set RELEASE_APK_CERT_SHA256 --repo "$repo"
  echo "GitHub secrets configured for $repo"
fi
