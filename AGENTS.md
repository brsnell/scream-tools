# AGENTS.md

Instructions for AI coding agents (Claude Code, OpenAI Codex, xAI Grok and others) working in this
repository. `CLAUDE.md` imports this file, so these rules apply to every agent.

## What this repository is

SCREAM Tools: free, MIT-licensed AI skills for FRC robot programming teams. Each skill lives in
`plugins/scream-tools/skills/<skill-name>/` and is also published as a Claude Code plugin
(`.claude-plugin/marketplace.json`, `plugins/scream-tools/.claude-plugin/plugin.json`).

## Writing skills: every skill must work in Claude Code, Codex and Grok

All three agents read the open Agent Skills format: a folder holding a `SKILL.md` with YAML
frontmatter, plus optional `scripts/`, `references/` and `assets/` folders. Write to that shared
format and treat anything agent-specific as an optional extra.

**Frontmatter**
- `name` and `description` are required.
- `name`: lowercase letters, digits and single hyphens, at most 64 characters, and identical to
  the skill's folder name.
- `description`: one line (no `>` or `|` YAML block), at most 1024 characters, no `<` or `>`.
  Say what the skill does and when to use it: Codex and Grok choose skills from this text alone.
- Allowed optional keys: `license`, `compatibility`, `metadata`, `allowed-tools`,
  `argument-hint`, `disable-model-invocation`, `user-invocable`, `when-to-use`, `model`, `effort`.
  Claude Code and Grok honor `allowed-tools`, `argument-hint` and `disable-model-invocation`;
  Codex ignores them. Do not add other keys.

**Body**
- Do not use Claude Code substitutions such as `$ARGUMENTS`, `$0`/`$1` or `${CLAUDE_SKILL_DIR}`
  in the body. Codex and Grok do not expand them, so the agent would see the literal text.
  Say it in words instead: "the folder the user named", "`scripts/run.sh` in this skill's
  folder (the folder that contains this `SKILL.md`)". `${CLAUDE_SKILL_DIR}` is fine inside
  `allowed-tools`, which only Claude Code and Grok read.
- Refer to bundled files by their path inside the skill folder (`scripts/...`,
  `references/...`) and tell the agent to run them by that folder's absolute path.
- Do not tell the agent to use tools by a product-specific name (for example "use the Read
  tool"). Describe the action ("read `structure.json`").
- Put the real work in a deterministic script where possible, so every agent gets the same result.
- Scripts must run on macOS, Linux and Windows (Git Bash), and must not need Claude Code. Offer a
  plain `java` / `python` fallback for machines without `bash`.

**Check before committing**

```bash
tests/check-skills.sh   # format rules above; also run first by tests/run-tests.sh and in CI
tests/run-tests.sh      # full tests (needs a JDK 17+)
```

**Document installation for all three agents** in `README.md` when adding a skill:
- Claude Code: the plugin, or copy the folder to `.claude/skills/<name>/`.
- Codex: copy the folder to `.agents/skills/<name>/` in the project, or `~/.agents/skills/<name>/`.
- Grok: it reads `.claude/skills/` and `.agents/skills/`, so either copy works; its own folder is
  `.grok/skills/<name>/`.

## Shared robot model

`FrcVisualize.java` and `FrcReview.java` each hold an identical copy of the parser and robot model,
between `// BEGIN SHARED ROBOT MODEL` and `// END SHARED ROBOT MODEL`, so each skill stays a single
file with no dependency on the other. Change both copies together; `tests/check-shared-model.sh`
(run by `tests/run-tests.sh`) fails if they differ.

## Other rules

- Never edit a team's robot source code from a skill unless that skill exists to do so.
- Tools in this repository must work offline and never send robot code anywhere.
