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
export PODVAL_CLOUD_ROOT="$WORK/cloud-root"
mkdir -p "$PODVAL_CLOUD_ROOT"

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
  env "$@" "$SCRIPT" --layout "$layout" >"$WORK/stdout" 2>"$WORK/stderr"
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

isolate_path() {
  local dest="$1" cmd path
  mkdir -p "$dest"
  for cmd in bash sort mktemp cmp mv mkdir rm dirname pwd; do
    path=$(command -v "$cmd")
    ln -s "$path" "$dest/$cmd"
  done
}

same_root_relative() {
  local base consumer dep layout
  base="$WORK/same-root"
  consumer="$base/site"
  dep="$base/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/site Podval/site \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/site "$consumer" > "$layout"
  printf '%s %s\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status same_root_relative 0
  expect_no_props same_root_relative
}

cross_tree_relative() {
  local base consumer dep layout
  base="$WORK/cross"
  consumer="$base/consumer"
  dep="$base/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/app OpenTorah/app \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$consumer" > "$layout"
  printf '%s %s\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status cross_tree_relative 0
  expect_props cross_tree_relative "$(printf '# layout-composites libDir\nlibDir=%s\n' "$dep")"
}

renamed_infra_clones_use_the_layout_path() {
  local base app ot cog layout line value
  base="$WORK/renamed"
  app="$base/repos/app"
  ot="$base/repos/opentorah-infra"
  cog="$base/repos/cognomath-infra"
  mkdir -p "$app" "$ot" "$cog"
  write_manifest "$app" example/app Podval/app \
    opentorah/infra OpenTorah/infra otInfraDir \
    cognomath/infra CognoMath/infra cogInfraDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$app" > "$layout"
  printf '%s %s\n' opentorah/infra "$ot" >> "$layout"
  printf '%s %s\n' cognomath/infra "$cog" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status renamed_infra_clones_use_the_layout_path 0
  expect_props renamed_infra_clones_use_the_layout_path "$(printf '%s\n' \
    "# layout-composites cogInfraDir" \
    "cogInfraDir=$cog" \
    "# layout-composites otInfraDir" \
    "otInfraDir=$ot")"
  while IFS= read -r line; do
    [[ "$line" == *=* ]] || continue
    value="${line#*=}"
    [[ "$value" != */infra ]] || fail "value ends with /infra: $value"
    [[ "$value" != *"/OpenTorah/infra"* ]] || fail "value contains /OpenTorah/infra: $value"
    [[ "$value" != *"/CognoMath/infra"* ]] || fail "value contains /CognoMath/infra: $value"
  done < "$(props_path)"
}

manifest_paths_write_nothing() {
  local base consumer dep layout
  base="$WORK/manifest-paths"
  consumer="$base/OpenTorah/app"
  dep="$base/Podval/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/app OpenTorah/app \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$consumer" > "$layout"
  printf '%s %s\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status manifest_paths_write_nothing 0
  expect_no_props manifest_paths_write_nothing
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
  local base app lib layout pulumi without
  base="$WORK/besom"
  app="$base/repos/app"
  lib="$base/repos/lib"
  mkdir -p "$app" "$lib"
  write_manifest "$app" example/app OpenTorah/app \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$app" > "$layout"
  printf '%s %s\n' example/lib "$lib" >> "$layout"
  use_home "$base/home-without"
  run_layout "$layout"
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
  run_layout "$layout"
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

malformed_layout_line_does_not_clobber() {
  local base dir layout props before
  base="$WORK/malformed-layout"
  dir="$base/repo"
  mkdir -p "$dir"
  layout="$base/layout"
  printf '%s %s\n' example/app "$dir" > "$layout"
  printf 'example/lib\n' >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status malformed_layout_line_does_not_clobber 1
  [[ "$(cat "$props")" == "$before" ]] || fail "malformed_layout_line_does_not_clobber changed the properties file"
  [[ "$RUN_STDERR" == *"layout-composites: $layout:2: malformed layout line"* ]] \
    || fail "malformed layout stderr: $RUN_STDERR"
}

relative_layout_path_rejected() {
  local base dir layout props before
  base="$WORK/relative-layout"
  dir="$base/repo"
  mkdir -p "$dir"
  layout="$base/layout"
  printf '%s %s\n' example/app "$dir" > "$layout"
  printf 'example/lib repos/lib\n' >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout"
  expect_status relative_layout_path_rejected 1
  [[ "$(cat "$props")" == "$before" ]] || fail "relative_layout_path_rejected changed the properties file"
  [[ "$RUN_STDERR" == *"layout-composites: $layout:2: malformed layout line"* ]] \
    || fail "relative layout stderr: $RUN_STDERR"
}

whitespace_comments_and_crlf_layout_accepted() {
  local base consumer dep layout
  base="$WORK/layout-skips"
  consumer="$base/consumer"
  dep="$base/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/app OpenTorah/app \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\r\n' example/app "$consumer" > "$layout"
  printf '   \r\n' >> "$layout"
  printf '  # clones\r\n' >> "$layout"
  printf '\r\n' >> "$layout"
  printf '%s %s\r\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status whitespace_comments_and_crlf_layout_accepted 0
  expect_props whitespace_comments_and_crlf_layout_accepted "$(printf '# layout-composites libDir\nlibDir=%s\n' "$dep")"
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

example_group_writes_one_owned_property() {
  local base consumer dep layout
  base="$WORK/example-group"
  consumer="$base/consumer"
  dep="$base/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/app Widgets/app \
    example/lib Example/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$consumer" > "$layout"
  printf '%s %s\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  run_layout "$layout"
  expect_status example_group_writes_one_owned_property 0
  expect_props example_group_writes_one_owned_property "$(printf '# layout-composites libDir\nlibDir=%s\n' "$dep")"
}

desktop_run_does_not_write() {
  local base consumer dep layout props before
  base="$WORK/desktop-refuse"
  consumer="$base/consumer"
  dep="$base/lib"
  mkdir -p "$consumer" "$dep"
  write_manifest "$consumer" example/app OpenTorah/app \
    example/lib Podval/lib libDir
  layout="$base/layout"
  printf '%s %s\n' example/app "$consumer" > "$layout"
  printf '%s %s\n' example/lib "$dep" >> "$layout"
  use_home "$base/home"
  mkdir -p "$HOME/.gradle"
  props="$(props_path)"
  printf 'keep=yes\n' > "$props"
  before=$(cat "$props")
  run_layout "$layout" -u PODVAL_CLOUD_ROOT
  if [[ -d /agent ]]; then
    # /agent is the cloud signal, so the write still happens on this machine.
    expect_status "cloud directory still writes" 0
    expect_props "cloud directory still writes" "$(printf 'keep=yes\n# layout-composites libDir\nlibDir=%s\n' "$dep")"
  else
    expect_status desktop_run_does_not_write 1
    [[ "$(cat "$props")" == "$before" ]] || fail "desktop_run_does_not_write changed the properties file"
    [[ "$RUN_STDERR" == *"refusing to write"* ]] || fail "desktop refuse stderr: $RUN_STDERR"
  fi
}

cloud_install_refuses_without_agent() {
  local status stderr
  if [[ -d /agent ]]; then
    return 0
  fi
  set +e
  stderr=$("$HERE/cloud-install" 2>&1 >/dev/null)
  status=$?
  set -e
  [[ "$status" -ne 0 ]] || fail "cloud-install ran without /agent"
  [[ "$stderr" == *"refusing to run outside the cloud environment"* ]] \
    || fail "cloud-install stderr: $stderr"
}

same_root_relative
cross_tree_relative
renamed_infra_clones_use_the_layout_path
manifest_paths_write_nothing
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
malformed_layout_line_does_not_clobber
relative_layout_path_rejected
whitespace_comments_and_crlf_layout_accepted
no_manifest_is_skipped
example_group_writes_one_owned_property
desktop_run_does_not_write
cloud_install_refuses_without_agent
