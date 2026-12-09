#!/usr/bin/env bash
# Exercises bin/layout-composites against temp layouts. HOME is this script's temp directory.
set -euo pipefail
unset CDPATH
unset PODVAL_CLOUD_LAYOUT || true
unset PODVAL_CLOUD_ROOT || true

HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
SCRIPT="$HERE/layout-composites"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
export HOME="$WORK/home"
mkdir -p "$HOME"

RUN_STATUS=0
RUN_STDOUT=""
RUN_STDERR=""
LAYOUT=""

fail() {
  printf 'layout-composites_test: %s\n' "$*" >&2
  exit 1
}

use_home() {
  export HOME="$1"
  mkdir -p "$HOME"
}

props_path() {
  printf '%s\n' "$HOME/.gradle/gradle.properties"
}

run_layout() {
  local layout="$1"
  shift
  set +e
  if [[ $# -gt 0 ]]; then
    env "$@" "$SCRIPT" --layout "$layout" >"$WORK/stdout" 2>"$WORK/stderr"
  else
    "$SCRIPT" --layout "$layout" >"$WORK/stdout" 2>"$WORK/stderr"
  fi
  RUN_STATUS=$?
  set -e
  RUN_STDOUT=$(cat "$WORK/stdout")
  RUN_STDERR=$(cat "$WORK/stderr")
}

expect_status() {
  local name="$1" want="$2"
  [[ "$RUN_STATUS" -eq "$want" ]] || fail "$name: exit $RUN_STATUS, stderr: $RUN_STDERR"
}

expect_no_props() {
  local name="$1"
  [[ ! -e "$(props_path)" ]] || fail "$name wrote $(cat "$(props_path)")"
}

expect_props() {
  local name="$1" expected="$2" actual
  [[ -f "$(props_path)" ]] || fail "$name: no properties file"
  actual=$(cat "$(props_path)")
  [[ "$actual" == "$expected" ]] || fail "$name properties:
$actual
--- expected ---
$expected"
}

repo_of_path() {
  case "$1" in
    Podval/podval-gradle) printf '%s\n' dubinsky/podval-gradle ;;
    Podval/xml) printf '%s\n' dubinsky/xml ;;
    Podval/site-publisher) printf '%s\n' dubinsky/site-publisher ;;
    Podval/scalajs-gradle) printf '%s\n' dubinsky/scalajs-gradle ;;
    Podval/pulumi) printf '%s\n' dubinsky/pulumi ;;
    Podval/cross-compile-example) printf '%s\n' dubinsky/cross-compile-example ;;
    Podval/gphoto-sync) printf '%s\n' dubinsky/gphoto-sync ;;
    Podval/dub.podval.org) printf '%s\n' dubinsky/dubinsky ;;
    Podval/www.podval.org) printf '%s\n' dubinsky/www.podval.org ;;
    Podval/infra) printf '%s\n' dubinsky/podval-infra ;;
    OpenTorah/opentorah.org) printf '%s\n' opentorah/opentorah ;;
    OpenTorah/alter-rebbe.org) printf '%s\n' opentorah/alter-rebbe.org ;;
    OpenTorah/chumashquestions.org) printf '%s\n' opentorah/chumashquestions.org ;;
    OpenTorah/infra) printf '%s\n' opentorah/infra ;;
    CognoMath/mathworlds-site) printf '%s\n' cognomath/mathworlds-site ;;
    CognoMath/infra) printf '%s\n' cognomath/infra ;;
    *) return 1 ;;
  esac
}

cloud_dir() {
  case "$1" in
    opentorah/infra) printf '%s\n' opentorah-infra ;;
    cognomath/infra) printf '%s\n' cognomath-infra ;;
    *) printf '%s\n' "${1#*/}" ;;
  esac
}

includes_of() {
  case "$1" in
    Podval/podval-gradle) ;;
    Podval/xml) printf '%s\n' "Podval/podval-gradle podvalGradleDir" ;;
    Podval/scalajs-gradle) printf '%s\n' "Podval/podval-gradle podvalGradleDir" ;;
    Podval/pulumi) printf '%s\n' "Podval/podval-gradle podvalGradleDir" ;;
    Podval/site-publisher)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/xml xmlDir"
      ;;
    Podval/cross-compile-example)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/scalajs-gradle scalajsGradleDir"
      ;;
    Podval/gphoto-sync) printf '%s\n' "Podval/podval-gradle podvalGradleDir" ;;
    Podval/dub.podval.org)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/site-publisher sitePublisherDir"
      ;;
    Podval/www.podval.org)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/site-publisher sitePublisherDir"
      ;;
    Podval/infra)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/pulumi pulumiDir"
      ;;
    OpenTorah/opentorah.org)
      printf '%s\n' \
        "Podval/podval-gradle podvalGradleDir" \
        "Podval/site-publisher sitePublisherDir" \
        "Podval/xml xmlDir"
      ;;
    OpenTorah/alter-rebbe.org)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/site-publisher sitePublisherDir"
      ;;
    OpenTorah/chumashquestions.org)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/site-publisher sitePublisherDir"
      ;;
    OpenTorah/infra)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/pulumi pulumiDir"
      ;;
    CognoMath/mathworlds-site)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/site-publisher sitePublisherDir"
      ;;
    CognoMath/infra)
      printf '%s\n' "Podval/podval-gradle podvalGradleDir" "Podval/pulumi pulumiDir"
      ;;
    *) return 1 ;;
  esac
}

ALL_SELVES=(
  Podval/podval-gradle
  Podval/xml
  Podval/scalajs-gradle
  Podval/pulumi
  Podval/site-publisher
  Podval/cross-compile-example
  Podval/gphoto-sync
  Podval/dub.podval.org
  Podval/www.podval.org
  Podval/infra
  OpenTorah/opentorah.org
  OpenTorah/alter-rebbe.org
  OpenTorah/chumashquestions.org
  OpenTorah/infra
  CognoMath/mathworlds-site
  CognoMath/infra
)

write_manifest() {
  local dir="$1" repo="$2" self="$3"
  shift 3
  mkdir -p "$dir/.podval"
  {
    printf 'repo: %s\n' "$repo"
    printf 'self: %s\n' "$self"
    if [[ $# -eq 0 ]]; then
      printf 'includes: []\n'
    else
      printf 'includes:\n'
      while [[ $# -ge 3 ]]; do
        printf '  - repo: %s\n' "$1"
        printf '    path: %s\n' "$2"
        printf '    property: %s\n' "$3"
        shift 3
      done
    fi
  } > "$dir/.podval/composites.yml"
}

write_closure_manifest() {
  local dir="$1" self="$2"
  local repo include_path property
  local -a args=()
  repo=$(repo_of_path "$self")
  while read -r include_path property; do
    [[ -n "${include_path:-}" ]] || continue
    args+=("$(repo_of_path "$include_path")" "$include_path" "$property")
  done < <(includes_of "$self")
  if [[ ${#args[@]} -eq 0 ]]; then
    write_manifest "$dir" "$repo" "$self"
  else
    write_manifest "$dir" "$repo" "$self" "${args[@]}"
  fi
}

build_tree() {
  local root="$1" style="$2"
  local self repo dir
  LAYOUT="$root/layout"
  : > "$LAYOUT"
  for self in "${ALL_SELVES[@]}"; do
    repo=$(repo_of_path "$self")
    if [[ "$style" == cloud ]]; then
      dir="$root/repos/$(cloud_dir "$repo")"
    else
      dir="$root/home/dub/$self"
    fi
    mkdir -p "$dir"
    write_closure_manifest "$dir" "$self"
    printf '%s %s\n' "$repo" "$dir" >> "$LAYOUT"
  done
}

isolate_path() {
  local dest="$1" cmd path
  mkdir -p "$dest"
  for cmd in bash sort mktemp cmp mv mkdir rm dirname pwd; do
    path=$(command -v "$cmd")
    ln -s "$path" "$dest/$cmd"
  done
}

derivation_hits_for_every_current_edge() {
  local self include_path property base consumer dep consumer_repo dep_repo layout count=0
  while IFS='|' read -r self include_path property; do
    [[ -n "$self" ]] || continue
    count=$((count + 1))
    base=$(mktemp -d "$WORK/hit.XXXXXX")
    consumer_repo=$(repo_of_path "$self")
    dep_repo=$(repo_of_path "$include_path")
    consumer="$base/$self"
    dep="$base/$include_path"
    mkdir -p "$consumer" "$dep"
    write_manifest "$consumer" "$consumer_repo" "$self" "$dep_repo" "$include_path" "$property"
    layout="$base/layout"
    printf '%s %s\n' "$consumer_repo" "$consumer" > "$layout"
    printf '%s %s\n' "$dep_repo" "$dep" >> "$layout"
    use_home "$base/home"
    run_layout "$layout"
    expect_status "derivation $self -> $include_path" 0
    expect_no_props "derivation $self -> $include_path"
  done <<'EOF'
Podval/xml|Podval/podval-gradle|podvalGradleDir
Podval/scalajs-gradle|Podval/podval-gradle|podvalGradleDir
Podval/pulumi|Podval/podval-gradle|podvalGradleDir
Podval/site-publisher|Podval/podval-gradle|podvalGradleDir
Podval/site-publisher|Podval/xml|xmlDir
Podval/cross-compile-example|Podval/podval-gradle|podvalGradleDir
Podval/cross-compile-example|Podval/scalajs-gradle|scalajsGradleDir
Podval/gphoto-sync|Podval/podval-gradle|podvalGradleDir
Podval/dub.podval.org|Podval/podval-gradle|podvalGradleDir
Podval/dub.podval.org|Podval/site-publisher|sitePublisherDir
Podval/www.podval.org|Podval/podval-gradle|podvalGradleDir
Podval/www.podval.org|Podval/site-publisher|sitePublisherDir
Podval/infra|Podval/podval-gradle|podvalGradleDir
Podval/infra|Podval/pulumi|pulumiDir
OpenTorah/opentorah.org|Podval/podval-gradle|podvalGradleDir
OpenTorah/opentorah.org|Podval/site-publisher|sitePublisherDir
OpenTorah/opentorah.org|Podval/xml|xmlDir
OpenTorah/alter-rebbe.org|Podval/podval-gradle|podvalGradleDir
OpenTorah/alter-rebbe.org|Podval/site-publisher|sitePublisherDir
OpenTorah/chumashquestions.org|Podval/podval-gradle|podvalGradleDir
OpenTorah/chumashquestions.org|Podval/site-publisher|sitePublisherDir
OpenTorah/infra|Podval/podval-gradle|podvalGradleDir
OpenTorah/infra|Podval/pulumi|pulumiDir
CognoMath/mathworlds-site|Podval/podval-gradle|podvalGradleDir
CognoMath/mathworlds-site|Podval/site-publisher|sitePublisherDir
CognoMath/infra|Podval/podval-gradle|podvalGradleDir
CognoMath/infra|Podval/pulumi|pulumiDir
EOF
  [[ "$count" -eq 27 ]] || fail "expected 27 derivation rows, saw $count"
}

same_root_relative() {
  local base consumer dep layout
  base="$WORK/same-root"
  consumer="$base/site-publisher"
  dep="$base/xml"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" dubinsky/site-publisher Podval/site-publisher \
    dubinsky/xml Podval/xml xmlDir
  layout="$base/layout"
  printf '%s %s\n' dubinsky/site-publisher "$consumer" > "$layout"
  printf '%s %s\n' dubinsky/xml "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status same_root_relative 0
  expect_no_props same_root_relative
}

cross_tree_relative() {
  local base consumer dep layout
  base="$WORK/cross"
  consumer="$base/consumer"
  dep="$base/xml"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/xml Podval/xml xmlDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$consumer" > "$layout"
  printf '%s %s\n' dubinsky/xml "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status cross_tree_relative 0
  expect_props cross_tree_relative "$(printf '# layout-composites xmlDir\nxmlDir=%s\n' "$dep")"
}

cloud_sibling_miss() {
  local base repos text
  base="$WORK/cloud"
  mkdir -p "$base"
  build_tree "$base" cloud
  use_home "$base/home"
  run_layout "$LAYOUT"
  expect_status cloud_sibling_miss 0
  repos="$base/repos"
  text=$(cat "$(props_path)")
  [[ "$text" != *dub.podval.org* ]] || fail "podvalGradleDir path contains dub.podval.org: $text"
  [[ "$text" != *scalajsGradleDir* ]] || fail "scalajsGradleDir was written: $text"
  expect_props cloud_sibling_miss "$(printf '%s\n' \
    "# layout-composites podvalGradleDir" \
    "podvalGradleDir=$repos/podval-gradle" \
    "# layout-composites pulumiDir" \
    "pulumiDir=$repos/pulumi" \
    "# layout-composites sitePublisherDir" \
    "sitePublisherDir=$repos/site-publisher" \
    "# layout-composites xmlDir" \
    "xmlDir=$repos/xml")"
}

desktop_hit_writes_nothing() {
  local base
  base="$WORK/desktop"
  mkdir -p "$base"
  build_tree "$base" desktop
  use_home "$base/gradle-home"
  run_layout "$LAYOUT"
  expect_status desktop_hit_writes_nothing 0
  expect_no_props desktop_hit_writes_nothing
}

shared_property_agreement() {
  local base c1 c2 dep layout
  base="$WORK/shared"
  c1="$base/c1"
  c2="$base/c2"
  dep="$base/podval-gradle"
  mkdir -p "$c1" "$c2" "$dep"
  write_manifest "$c1" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/podval-gradle Podval/podval-gradle podvalGradleDir
  write_manifest "$c2" opentorah/alter-rebbe.org OpenTorah/alter-rebbe.org \
    dubinsky/podval-gradle Podval/podval-gradle podvalGradleDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$c1" > "$layout"
  printf '%s %s\n' opentorah/alter-rebbe.org "$c2" >> "$layout"
  printf '%s %s\n' dubinsky/podval-gradle "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status shared_property_agreement 0
  expect_props shared_property_agreement "$(printf '# layout-composites podvalGradleDir\npodvalGradleDir=%s\n' "$dep")"
}

conflicting_property_paths() {
  local base c1 c2 dep1 dep2 layout props before
  base="$WORK/conflict"
  c1="$base/c1"
  c2="$base/c2"
  dep1="$base/podval-gradle"
  dep2="$base/xml"
  mkdir -p "$c1" "$c2" "$dep1" "$dep2"
  write_manifest "$c1" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/podval-gradle Podval/podval-gradle podvalGradleDir
  write_manifest "$c2" opentorah/alter-rebbe.org OpenTorah/alter-rebbe.org \
    dubinsky/xml Podval/xml podvalGradleDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$c1" > "$layout"
  printf '%s %s\n' opentorah/alter-rebbe.org "$c2" >> "$layout"
  printf '%s %s\n' dubinsky/podval-gradle "$dep1" >> "$layout"
  printf '%s %s\n' dubinsky/xml "$dep2" >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status conflicting_property_paths 1
  [[ "$(cat "$props")" == "$before" ]] || fail "conflicting_property_paths changed the properties file"
  [[ "$RUN_STDERR" == *"podvalGradleDir resolves to more than one clone"* ]] || fail "conflict stderr: $RUN_STDERR"
}

unknown_key_still_rejected() {
  local base dir layout props before
  base="$WORK/unknown"
  dir="$base/repo"
  mkdir -p "$dir/.podval"
  cat > "$dir/.podval/composites.yml" <<'EOF'
repo: opentorah/opentorah
self: OpenTorah/opentorah.org
includes:
  - repo: dubinsky/xml
    path: Podval/xml
    property: xmlDir
    note: extra
EOF
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$dir" > "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status unknown_key_still_rejected 1
  [[ "$(cat "$props")" == "$before" ]] || fail "unknown_key_still_rejected changed the properties file"
  [[ "$RUN_STDERR" == *"unknown key: note"* ]] || fail "unknown key stderr: $RUN_STDERR"
}

missing_property_rejected() {
  local base dir layout props before
  base="$WORK/missing"
  dir="$base/repo"
  mkdir -p "$dir/.podval"
  cat > "$dir/.podval/composites.yml" <<'EOF'
repo: opentorah/opentorah
self: OpenTorah/opentorah.org
includes:
  - repo: dubinsky/xml
    path: Podval/xml
EOF
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$dir" > "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status missing_property_rejected 1
  [[ "$(cat "$props")" == "$before" ]] || fail "missing_property_rejected changed the properties file"
  [[ "$RUN_STDERR" == *"include is missing property"* ]] || fail "missing property stderr: $RUN_STDERR"
}

besom_does_not_change_the_file() {
  local base pulumi without
  base="$WORK/besom"
  mkdir -p "$base"
  build_tree "$base" cloud
  use_home "$base/home-without"
  run_layout "$LAYOUT"
  expect_status "besom without settings" 0
  without="$base/without.properties"
  cp "$(props_path)" "$without"
  pulumi="$base/repos/pulumi/domain-infra/besom"
  mkdir -p "$pulumi"
  cat > "$pulumi/settings.gradle" <<'EOF'
providers.gradleProperty('podvalGradleDir').getOrElse('../../../podval-gradle')
providers.gradleProperty('pulumiDir').getOrElse('../..')
EOF
  use_home "$base/home-with"
  run_layout "$LAYOUT"
  expect_status "besom with settings" 0
  cmp -s "$without" "$(props_path)" || fail "besom changed the properties file"
}

absent_dependency() {
  local base consumer layout
  base="$WORK/absent"
  consumer="$base/consumer"
  mkdir -p "$consumer"
  write_manifest "$consumer" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/xml Podval/xml xmlDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$consumer" > "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status absent_dependency 0
  expect_no_props absent_dependency
}

unmarked_key_left_alone() {
  local base consumer dep layout
  base="$WORK/unmarked"
  consumer="$base/consumer"
  dep="$base/podval-gradle"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/podval-gradle Podval/podval-gradle podvalGradleDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$consumer" > "$layout"
  printf '%s %s\n' dubinsky/podval-gradle "$dep" >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  printf 'podvalGradleDir=/custom\n' > "$(props_path)"
  run_layout "$layout"
  expect_status unmarked_key_left_alone 0
  expect_props unmarked_key_left_alone "$(printf 'podvalGradleDir=/custom\n')"
  [[ "$RUN_STDERR" == *"leaving unmarked podvalGradleDir"* ]] || fail "unmarked stderr: $RUN_STDERR"
}

owned_key_replaced_on_miss() {
  local base consumer dep layout
  base="$WORK/owned"
  consumer="$base/consumer"
  dep="$base/podval-gradle"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" opentorah/opentorah OpenTorah/opentorah.org \
    dubinsky/podval-gradle Podval/podval-gradle podvalGradleDir
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$consumer" > "$layout"
  printf '%s %s\n' dubinsky/podval-gradle "$dep" >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  printf '# layout-composites podvalGradleDir\npodvalGradleDir=/old/path\n' > "$(props_path)"
  run_layout "$layout"
  expect_status owned_key_replaced_on_miss 0
  expect_props owned_key_replaced_on_miss "$(printf '# layout-composites podvalGradleDir\npodvalGradleDir=%s\n' "$dep")"
}

manifest_repo_mismatch() {
  local base dir layout props before
  base="$WORK/mismatch"
  dir="$base/site-publisher"
  mkdir -p "$dir/.podval"
  cat > "$dir/.podval/composites.yml" <<'EOF'
repo: dubinsky/xml
self: Podval/site-publisher
includes:
  - repo: dubinsky/podval-gradle
    path: Podval/podval-gradle
    property: podvalGradleDir
EOF
  layout="$base/layout"
  printf '%s %s\n' dubinsky/site-publisher "$dir" > "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status manifest_repo_mismatch 1
  [[ "$(cat "$props")" == "$before" ]] || fail "manifest_repo_mismatch changed the properties file"
  [[ "$RUN_STDERR" == *"layout-composites: manifest repo dubinsky/xml does not match dubinsky/site-publisher"* ]] \
    || fail "mismatch stderr: $RUN_STDERR"
}

parse_error_does_not_clobber() {
  local base dir layout props before
  base="$WORK/tab"
  dir="$base/repo"
  mkdir -p "$dir/.podval"
  printf 'repo: opentorah/opentorah\nself: OpenTorah/opentorah.org\nincludes:\n  - repo: dubinsky/xml\n\tpath: Podval/xml\n    property: xmlDir\n' \
    > "$dir/.podval/composites.yml"
  layout="$base/layout"
  printf '%s %s\n' opentorah/opentorah "$dir" > "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status parse_error_does_not_clobber 1
  [[ "$(cat "$props")" == "$before" ]] || fail "parse_error_does_not_clobber changed the properties file"
  [[ "$RUN_STDERR" == *"tabs are not allowed"* ]] || fail "parse stderr: $RUN_STDERR"
}

no_manifest_is_skipped() {
  local base dir layout bindir props
  base="$WORK/nomanifest"
  dir="$base/clone"
  mkdir -p "$dir"
  printf 'rootProject.name = "example"\n' > "$dir/settings.gradle"
  layout="$base/layout-clone"
  printf '%s %s\n' dubinsky/xml "$dir" > "$layout"
  bindir="$base/bin"
  isolate_path "$bindir"
  use_home "$base/home-clone"
  run_layout "$layout" "PATH=$bindir"
  expect_status "no manifest clone" 0
  expect_no_props "no manifest clone"

  layout="$base/layout-empty"
  : > "$layout"
  use_home "$base/home-empty"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf '# layout-composites podvalGradleDir\npodvalGradleDir=/agent/repos/podval-gradle\n' > "$props"
  run_layout "$layout" "PATH=$bindir"
  expect_status "no manifest empty" 0
  if [[ -f "$props" ]] && grep -q podvalGradleDir "$props"; then
    fail "owned podvalGradleDir was not removed: $(cat "$props")"
  fi
}

derivation_hits_for_every_current_edge
same_root_relative
cross_tree_relative
cloud_sibling_miss
desktop_hit_writes_nothing
shared_property_agreement
conflicting_property_paths
unknown_key_still_rejected
missing_property_rejected
besom_does_not_change_the_file
absent_dependency
unmarked_key_left_alone
owned_key_replaced_on_miss
manifest_repo_mismatch
parse_error_does_not_clobber
no_manifest_is_skipped
