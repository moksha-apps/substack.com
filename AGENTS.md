# Substack for Android

## Feature tracking

Read [SPEC.md](SPEC.md) for the intended experience and [TODO.md](TODO.md) for the work list. Check current behavior and project constraints separately. A target feature alone grants no permission to change code or perform a site action.

Whenever you implement a feature, discover existing support or reason through the spec, reconcile the affected tasks with the thread's decisions. Add missing items, split partial work, revise changed requirements and remove duplicates or superseded tasks. Preserve unrelated verification notes. If the task must stay read-only, report the proposed changes instead.

Use status marks only in TODO.md. Mark a verified feature or completed note with ✅ and check its box. Leave ordinary open or unassessed work unchecked without a mark. For incomplete work use ❌ for a direct conflict with the applet's goals or ⚠️ for a partial or uncertain conflict. Give the reason and what would settle it. Revisit marks when decisions or evidence change. Keep the spec free of status marks.

Read the project's MStack START.md when installed, otherwise use the matching Moksha checkout’s mstack/START.md. For applet design, follow the selected MStack guide. For new applets or requested theme changes, open skills/mstack-theme/SKILL.md in that guide. For redesigns use workflows/redesign.md. Preserve existing themes for local UI fixes.

Start with the [README](README.md), [manifest](moksha.json), [website observations](docs/site.md) and [plan](docs/plan.md). Keep Java Views separate from the TypeScript page adapter. Verify the person behind a browser slot before showing private data. Keep local drafts separate from website publication. Use the default Dev build and follow the workspace device rules.
