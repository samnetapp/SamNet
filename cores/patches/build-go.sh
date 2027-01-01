#!/bin/bash
# usage: build-go.sh name srcdir pkgpath [targets]
export PATH=/workspace/work/tools/go/bin:$PATH GOPATH=/workspace/work/tools/gopath GOMODCACHE=/workspace/work/tools/gopath/mod GOCACHE=/tmp/gocache GOTOOLCHAIN=local GOFLAGS=-mod=mod
name=$1; dir=$2; pkg=$3; targets=${4:-"android/arm64 linux/arm linux/arm64"}
cd /workspace/work/sc/src/$dir || exit 1
cp /workspace/work/sc/zz_samnet_dns.go $pkg/ 2>/dev/null
for t in $targets; do
  os=${t%/*}; arch=${t#*/}; tag=$os-$arch; [ $os = linux ] && [ $arch = arm ] && tag=android-arm
  [ $os = linux ] && [ $arch = arm64 ] && tag=linux-arm64
  mkdir -p /workspace/work/sc/out/$tag
  CGO_ENABLED=0 GOOS=$os GOARCH=$arch GOARM=7 go build -trimpath -ldflags "-s -w -buildid=" -o /workspace/work/sc/out/$tag/$name ./$pkg && echo "OK $name $tag" || echo "FAIL $name $tag"
done
