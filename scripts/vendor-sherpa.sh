#!/usr/bin/env bash
#
# vendor-sherpa.sh — sherpa-onnx의 GitHub 릴리스 바이너리를 third-party-repo/에 Maven 레이아웃으로 둔다.
#
# sherpa-onnx는 Maven Central에 없다. 음성 모듈(kmp-speech)이 일반 Gradle 의존성으로 쓰도록
# 원본 릴리스 파일을 수정 없이 아래 좌표로 둔다(Apache-2.0, 재배포 허용).
#   com.isroot.lmbridge-kmp.thirdparty:sherpa-onnx-android:<ver>        (AAR, onnxruntime 정적 링크판)
#   com.isroot.lmbridge-kmp.thirdparty:sherpa-onnx-jvm:<ver>            (Java API JAR)
#   com.isroot.lmbridge-kmp.thirdparty:sherpa-onnx-native-<os-arch>:<ver> (데스크톱 네이티브 JAR)
# kmp-speech를 배포할 때는 이 좌표들도 packages 저장소에 함께 올려야 소비자 빌드가 의존성을 푼다.
#
# 사용: ./scripts/vendor-sherpa.sh [버전]   (기본 2.0.1)
set -euo pipefail
VER="${1:-2.0.1}"
cd "$(dirname "$0")/.."
G="com/isroot/lmbridge-kmp/thirdparty"
REPO="third-party-repo/$G"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

put() { # artifactId 파일 packaging
  local aid="$1" file="$2" pkg="$3" dir="$REPO/$1/$VER"
  mkdir -p "$dir"
  cp "$file" "$dir/$aid-$VER.$pkg"
  cat > "$dir/$aid-$VER.pom" <<POM
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.isroot.lmbridge-kmp.thirdparty</groupId>
  <artifactId>$aid</artifactId>
  <version>$VER</version>
  <packaging>$pkg</packaging>
  <description>Unmodified mirror of k2-fsa/sherpa-onnx v$VER release asset ($(basename "$file"))</description>
  <licenses><license><name>Apache-2.0</name></license></licenses>
</project>
POM
  echo "  $aid ($(du -h "$file" | cut -f1))"
}

echo "==> sherpa-onnx v$VER 내려받기"
gh release download "v$VER" -R k2-fsa/sherpa-onnx -D "$TMP" \
  -p "sherpa-onnx-static-link-onnxruntime-$VER.aar" -p "sherpa-onnx-jvm-$VER.jar" \
  -p "sherpa-onnx-native-lib-*-$VER.jar"
put sherpa-onnx-android "$TMP/sherpa-onnx-static-link-onnxruntime-$VER.aar" aar
put sherpa-onnx-jvm "$TMP/sherpa-onnx-jvm-$VER.jar" jar
for f in "$TMP"/sherpa-onnx-native-lib-*-"$VER".jar; do
  plat="$(basename "$f" | sed -E "s/sherpa-onnx-native-lib-(.*)-$VER\.jar/\1/")"
  put "sherpa-onnx-native-$plat" "$f" jar
done
echo "==> 완료: third-party-repo/"
