#!/usr/bin/env bash
# Exercises bin/agents-root against temporary checkouts.
set -euo pipefail
unset CDPATH

HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
SCRIPT="$HERE/agents-root"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

fail() {
  printf 'agents-root_test: %s\n' "$*" >&2
  exit 1
}

make_checkout() {
  local dir="$1" url="$2"
  mkdir -p "$dir"
  git -C "$dir" init -q
  git -C "$dir" remote add origin "$url"
}

run_root() {
  local cwd="$1"
  local search="${2:-$cwd}"
  set +e
  (cd -- "$cwd" && AGENTS_ROOT_SEARCH="$search" "$SCRIPT") >"$WORK/stdout" 2>"$WORK/stderr"
  RUN_STATUS=$?
  set -e
  RUN_STDOUT=$(cat "$WORK/stdout")
  RUN_STDERR=$(cat "$WORK/stderr")
}

expect_status() {
  local name="$1" want="$2"
  [[ "$RUN_STATUS" -eq "$want" ]] || fail "$name: exit $RUN_STATUS, stderr: $RUN_STDERR"
}

matching_https_origin() {
  local dir="$WORK/https/podval-gradle"
  make_checkout "$dir" "https://github.com/dubinsky/podval-gradle.git"
  run_root "$dir"
  expect_status matching_https_origin 0
  [[ "$RUN_STDOUT" == "$dir" ]] || fail "matching_https_origin stdout: $RUN_STDOUT"
}

matching_ssh_origin() {
  local dir="$WORK/ssh/podval-gradle"
  make_checkout "$dir" "git@github.com:dubinsky/podval-gradle.git"
  run_root "$dir"
  expect_status matching_ssh_origin 0
  [[ "$RUN_STDOUT" == "$dir" ]] || fail "matching_ssh_origin stdout: $RUN_STDOUT"
}

credential_url_is_not_printed() {
  local dir="$WORK/cred/podval-gradle"
  make_checkout "$dir" "https://x-access-token:secret@github.com/dubinsky/podval-gradle.git"
  run_root "$dir"
  expect_status credential_url_is_not_printed 0
  [[ "$RUN_STDOUT" == "$dir" ]] || fail "credential stdout: $RUN_STDOUT"
  [[ "$RUN_STDOUT" != *secret* ]] || fail "credential leaked on stdout"
  [[ "$RUN_STDERR" != *secret* ]] || fail "credential leaked on stderr"
}

renamed_directory() {
  local dir="$WORK/renamed/gradle-checkout"
  make_checkout "$dir" "https://github.com/dubinsky/podval-gradle"
  run_root "$dir"
  expect_status renamed_directory 0
  [[ "$RUN_STDOUT" == "$dir" ]] || fail "renamed_directory stdout: $RUN_STDOUT"
}

linked_worktree() {
  local main="$WORK/worktree/main"
  local linked="$WORK/worktree/linked"
  make_checkout "$main" "https://github.com/dubinsky/podval-gradle.git"
  git -C "$main" -c user.email=test@example.com -c user.name=test commit -q --allow-empty -m init
  git -C "$main" worktree add -q "$linked"
  run_root "$linked"
  expect_status linked_worktree 0
  [[ "$RUN_STDOUT" == "$linked" ]] || fail "linked_worktree stdout: $RUN_STDOUT"
}

non_matching_origin_is_absent() {
  local dir="$WORK/other/xml"
  make_checkout "$dir" "https://github.com/dubinsky/xml.git"
  run_root "$dir"
  expect_status non_matching_origin_is_absent 0
  [[ "$RUN_STDOUT" == "https://raw.githubusercontent.com/dubinsky/podval-gradle/master/agents/README.md" ]] \
    || fail "absent stdout: $RUN_STDOUT"
}

sibling_checkout() {
  local root="$WORK/siblings"
  local consumer="$root/xml"
  local gradle="$root/podval-gradle"
  make_checkout "$consumer" "https://github.com/dubinsky/xml.git"
  make_checkout "$gradle" "https://github.com/dubinsky/podval-gradle.git"
  run_root "$consumer" "$root"
  expect_status sibling_checkout 0
  [[ "$RUN_STDOUT" == "$gradle" ]] || fail "sibling_checkout stdout: $RUN_STDOUT"
}

first_match_wins() {
  local root="$WORK/two"
  make_checkout "$root/one" "https://github.com/dubinsky/podval-gradle.git"
  make_checkout "$root/two" "git@github.com:dubinsky/podval-gradle.git"
  run_root "$root/one" "$root/one:$root/two"
  expect_status first_match_wins 0
  [[ "$RUN_STDOUT" == "$root/one" ]] || fail "first_match_wins stdout: $RUN_STDOUT"
}

script_checkout_wins_over_cwd() {
  local owner="$WORK/owner/podval-gradle"
  local decoy="$WORK/decoy/podval-gradle"
  local elsewhere="$WORK/elsewhere"
  make_checkout "$owner" "https://github.com/dubinsky/podval-gradle.git"
  make_checkout "$decoy" "https://github.com/dubinsky/podval-gradle.git"
  mkdir -p "$owner/bin" "$elsewhere"
  cp "$SCRIPT" "$owner/bin/agents-root"
  chmod +x "$owner/bin/agents-root"
  set +e
  (cd -- "$elsewhere" && unset AGENTS_ROOT_SEARCH && "$owner/bin/agents-root") >"$WORK/stdout" 2>"$WORK/stderr"
  RUN_STATUS=$?
  set -e
  RUN_STDOUT=$(cat "$WORK/stdout")
  expect_status script_checkout_wins_over_cwd 0
  [[ "$RUN_STDOUT" == "$owner" ]] || fail "script_checkout stdout: $RUN_STDOUT"
}

subdirectory_prints_toplevel() {
  local dir="$WORK/subdir/podval-gradle"
  make_checkout "$dir" "https://github.com/dubinsky/podval-gradle.git"
  mkdir -p "$dir/bin"
  run_root "$dir/bin" "$dir/bin"
  expect_status subdirectory_prints_toplevel 0
  [[ "$RUN_STDOUT" == "$dir" ]] || fail "subdirectory stdout: $RUN_STDOUT"
}

deep_directory_finds_sibling() {
  local root="$WORK/deep"
  local nested="$root/xml/src/main"
  local gradle="$root/podval-gradle"
  make_checkout "$root/xml" "https://github.com/dubinsky/xml.git"
  make_checkout "$gradle" "https://github.com/dubinsky/podval-gradle.git"
  mkdir -p "$nested"
  set +e
  (cd -- "$nested" && unset AGENTS_ROOT_SEARCH && "$SCRIPT") >"$WORK/stdout" 2>"$WORK/stderr"
  RUN_STATUS=$?
  set -e
  RUN_STDOUT=$(cat "$WORK/stdout")
  RUN_STDERR=$(cat "$WORK/stderr")
  expect_status deep_directory_finds_sibling 0
  if [[ -d /agent/repos/podval-gradle ]]; then
    [[ "$RUN_STDOUT" == "/agent/repos/podval-gradle" || "$RUN_STDOUT" == "$gradle" ]] \
      || fail "deep_directory stdout: $RUN_STDOUT"
  else
    [[ "$RUN_STDOUT" == "$gradle" ]] || fail "deep_directory stdout: $RUN_STDOUT"
  fi
}

matching_https_origin
matching_ssh_origin
credential_url_is_not_printed
renamed_directory
linked_worktree
non_matching_origin_is_absent
sibling_checkout
first_match_wins
script_checkout_wins_over_cwd
subdirectory_prints_toplevel
deep_directory_finds_sibling
