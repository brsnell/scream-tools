#!/usr/bin/env bash
# Checks that every skill in this repository works in Claude Code, OpenAI Codex and xAI Grok.
# The rules are in AGENTS.md under "Writing skills". Usage: tests/check-skills.sh
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
fail=0
count=0
err() { echo "FAIL: $1: $2"; fail=$((fail + 1)); }

# Frontmatter keys the three agents understand. Codex and Grok ignore the Claude-only ones.
known_keys=" name description license compatibility metadata allowed-tools argument-hint \
disable-model-invocation user-invocable when-to-use model effort "

while IFS= read -r skill; do
  count=$((count + 1))
  dir="$(dirname "$skill")"
  folder="$(basename "$dir")"
  rel="${skill#"$repo"/}"
  content="$(tr -d '\r' < "$skill")"

  if [ "$(printf '%s\n' "$content" | head -n1)" != "---" ]; then
    err "$rel" "must start with a '---' frontmatter block"; continue
  fi
  front="$(printf '%s\n' "$content" | awk 'NR==1{next} /^---$/{exit} {print}')"
  body="$(printf '%s\n' "$content" | awk 'NR==1{next} f{print} /^---$/{f=1}')"

  # Only known top-level keys.
  while IFS= read -r key; do
    [ -z "$key" ] && continue
    case "$known_keys" in *" $key "*) ;; *) err "$rel" "unknown frontmatter key '$key'" ;; esac
  done < <(printf '%s\n' "$front" | grep -oE '^[A-Za-z][A-Za-z0-9_-]*:' | tr -d ':')

  # name: required, lowercase letters/digits/hyphens, at most 64 characters, same as the folder.
  name="$(printf '%s\n' "$front" | sed -n 's/^name:[[:space:]]*//p' | head -n1 | tr -d "\"'")"
  if [ -z "$name" ]; then err "$rel" "missing 'name'"
  else
    printf '%s' "$name" | grep -qE '^[a-z0-9]+(-[a-z0-9]+)*$' \
      || err "$rel" "name '$name' must be lowercase letters, digits and single hyphens"
    [ "${#name}" -le 64 ] || err "$rel" "name is longer than 64 characters"
    [ "$name" = "$folder" ] || err "$rel" "name '$name' must match its folder '$folder'"
  fi

  # description: required, one line, at most 1024 characters, no angle brackets.
  desc="$(printf '%s\n' "$front" | sed -n 's/^description:[[:space:]]*//p' | head -n1)"
  if [ -z "$desc" ]; then err "$rel" "missing 'description'"
  else
    case "$desc" in
      '>'*|'|'*) err "$rel" "write the description on one line, not as a YAML block" ;;
      *'<'*|*'>'*) err "$rel" "description must not contain '<' or '>'" ;;
    esac
    [ "$(printf '%s' "$desc" | wc -m)" -le 1024 ] || err "$rel" "description is longer than 1024 characters"
  fi

  # The body is read by every agent, so it must not rely on Claude Code's substitutions.
  for var in '$ARGUMENTS' '${CLAUDE_' '$CLAUDE_'; do
    case "$body" in *"$var"*) err "$rel" "body uses Claude-only '$var'; describe it in words instead" ;; esac
  done

  # Bundled files the body names must exist.
  while IFS= read -r ref; do
    [ -e "$dir/$ref" ] || err "$rel" "refers to '$ref', which is not in the skill folder"
  done < <(printf '%s\n' "$body" | grep -oE '(scripts|references|assets)/[A-Za-z0-9._/-]+' | sort -u)
done < <(find "$repo/plugins" -name SKILL.md -path '*/skills/*' | sort)

[ "$count" -gt 0 ] || { echo "FAIL: no skills found"; exit 1; }
echo "skills: $count checked, $fail problem(s)"
[ "$fail" -eq 0 ]
