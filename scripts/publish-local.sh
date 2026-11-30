#!/usr/bin/env bash
#
# publish-local.sh — LMBridge KMP를 빌드해 Maven 산출물을 만들고, r00tIsRoot/packages 저장소의
# gh-pages 브랜치(= https://r00tisroot.github.io/packages/ Maven 저장소)로 배포한다.
# 인증은 사용자의 git 자격증명을 쓴다.
#
# KMP는 아티팩트가 셋이다. 소비자는 kmp만 선언하지만, 그 Gradle 메타데이터가 가리키는
# 플랫폼 아티팩트도 함께 있어야 의존성이 풀리므로 셋을 같은 버전으로 한꺼번에 올린다.
# 모두 그룹 com.isroot.lmbridge-kmp 아래 한 폴더에 모인다.
#   com/isroot/lmbridge-kmp/kmp           공통 메타데이터
#   com/isroot/lmbridge-kmp/kmp-android   Android AAR
#   com/isroot/lmbridge-kmp/kmp-desktop   데스크톱 JAR
#
# 사용:
#   ./scripts/publish-local.sh            # 빌드 → 복사 → commit → push
#   DRY_RUN=1 ./scripts/publish-local.sh  # push 직전까지만(배포 안 함, 검증용)
#
# 환경변수:
#   PACKAGES_DIR  packages 저장소를 클론/재사용할 경로 (기본: ~/.cache/lmbridge-packages, LMBridge와 공유)
#   DRY_RUN=1     push 생략
set -euo pipefail

GROUP_PATH="com/isroot/lmbridge-kmp"
ARTIFACTS=(kmp kmp-android kmp-desktop kmp-core kmp-core-android kmp-core-desktop kmp-speech kmp-speech-android kmp-speech-desktop)
LOCAL_REPO="build/repo/${GROUP_PATH}"
# kmp-speech가 의존하는 sherpa-onnx 미러(scripts/vendor-sherpa.sh). 이미 올라가 있으면 덮어써도 내용이 같다.
THIRD_PARTY_REPO="third-party-repo/${GROUP_PATH}/thirdparty"
PACKAGES_REMOTE="https://github.com/r00tIsRoot/packages.git"
PACKAGES_DIR="${PACKAGES_DIR:-$HOME/.cache/lmbridge-packages}"
DRY_RUN="${DRY_RUN:-0}"

# 저장소 루트로 이동(scripts/의 상위)
cd "$(dirname "$0")/.."

echo "==> 1) Gradle publish (로컬 저장소로)"
# build/repo는 루트에 있어 gradle clean이 지우지 않는다. 예전 버전이 남아 있으면 엉뚱한 버전을 고를 수 있어 먼저 비운다
# (실제로 0.2.0 준비 중 남아 있던 0.1.1을 골라 배포 대상으로 삼은 적이 있다).
rm -rf build/repo
./gradlew clean :lmbridge-kmp-core:publishAllPublicationsToLocalRepository \
  :lmbridge-kmp:publishAllPublicationsToLocalRepository \
  :lmbridge-kmp-speech:publishAllPublicationsToLocalRepository --no-daemon

echo "==> 2) 버전 확인 (루트 build.gradle.kts 의 lmbridgeVersion)"
VERSION="$(sed -nE 's/^extra\["lmbridgeVersion"\] = "([^"]+)".*/\1/p' build.gradle.kts)"
if [ -z "${VERSION}" ]; then
  echo "!! ${LOCAL_REPO}/kmp 에서 버전 디렉터리를 찾지 못했습니다." >&2
  exit 1
fi
echo "    version = ${VERSION}"
for artifact in "${ARTIFACTS[@]}"; do
  if [ ! -d "${LOCAL_REPO}/${artifact}/${VERSION}" ]; then
    echo "!! ${artifact} ${VERSION} 산출물이 없습니다. 일부만 배포하면 의존성이 풀리지 않으므로 중단합니다." >&2
    exit 1
  fi
done

# 태그 기반 자동 실행 시, 태그 버전(vX.Y.Z)과 build.gradle 버전이 일치하는지 검증
if [ -n "${EXPECT_VERSION:-}" ] && [ "${EXPECT_VERSION}" != "${VERSION}" ]; then
  echo "!! 태그 버전(${EXPECT_VERSION})과 빌드 버전(${VERSION})이 다릅니다." >&2
  echo "   루트 build.gradle.kts 의 lmbridgeVersion 을 ${EXPECT_VERSION} 로 맞추고 다시 태그하세요." >&2
  exit 1
fi

echo "==> 3) packages(gh-pages) 준비: ${PACKAGES_DIR}"
if [ -d "${PACKAGES_DIR}/.git" ]; then
  git -C "${PACKAGES_DIR}" fetch --quiet origin gh-pages
  git -C "${PACKAGES_DIR}" checkout --quiet gh-pages
  git -C "${PACKAGES_DIR}" reset --hard --quiet origin/gh-pages
else
  git clone --quiet --branch gh-pages --single-branch "${PACKAGES_REMOTE}" "${PACKAGES_DIR}"
fi

# 이미 배포된 버전은 덮어쓰지 않는다(소비 앱이 받은 내용과 달라진다). 버전을 올려서 다시 배포한다.
for artifact in "${ARTIFACTS[@]}"; do
  if [ -d "${PACKAGES_DIR}/${GROUP_PATH}/${artifact}/${VERSION}" ]; then
    echo "!! ${artifact} ${VERSION} 은 이미 배포되어 있습니다. 버전을 올리세요(덮어쓰기 금지)." >&2
    exit 1
  fi
done

echo "==> 4) 산출물 복사 (버전 디렉터리만 — maven-metadata는 건드리지 않음)"
for artifact in "${ARTIFACTS[@]}"; do
  DEST="${PACKAGES_DIR}/${GROUP_PATH}/${artifact}/${VERSION}"
  mkdir -p "${DEST}"
  cp -R "${LOCAL_REPO}/${artifact}/${VERSION}/." "${DEST}/"
  echo "    ${artifact}/${VERSION}"
done

if [ -d "${THIRD_PARTY_REPO}" ]; then
  mkdir -p "${PACKAGES_DIR}/${GROUP_PATH}/thirdparty"
  cp -R "${THIRD_PARTY_REPO}/." "${PACKAGES_DIR}/${GROUP_PATH}/thirdparty/"
  echo "    thirdparty (sherpa-onnx)"
else
  echo "!! ${THIRD_PARTY_REPO} 없음 — ./scripts/vendor-sherpa.sh 를 먼저 실행하세요." >&2
  exit 1
fi

echo "==> 5) commit & push"
cd "${PACKAGES_DIR}"
git add .
if git diff --staged --quiet; then
  echo "    변경 없음 — ${VERSION}는 이미 배포되어 있습니다. (버전을 올리세요)"
  exit 0
fi
git commit --quiet -m "Release lmbridge-kmp v${VERSION}"
if [ "${DRY_RUN}" = "1" ]; then
  echo "    DRY_RUN=1 → push 생략. 아래에서 커밋 확인 후 수동 push 가능:"
  echo "      git -C '${PACKAGES_DIR}' push origin gh-pages"
else
  git push origin gh-pages
  echo "    배포 완료: https://r00tisroot.github.io/packages/${GROUP_PATH}/kmp/${VERSION}/"
fi
