#!/usr/bin/env python3
"""
Modular patch engine for chezokfi UI Editor CI workflows:
- apply: applies patch JSONs safely (with auto-imports for common Compose symbols)
- report-error: builds ui_edits/last_error_for_ai.md from Gradle errors or merge conflicts
"""
import argparse
import glob
import json
import os
import re
import shutil
import sys
import time

ALLOWED_PATH = re.compile(r"^(app|ui|krespot-[a-z]+)/src/.+\.(kt|xml)$")

# Common Compose / Kotlin imports frequently omitted by free AI models
AUTO_IMPORTS = [
    (re.compile(r"\.border\s*\("), "androidx.compose.foundation.border"),
    (re.compile(r"\.clip\s*\("), "androidx.compose.ui.draw.clip"),
    (re.compile(r"\.background\s*\("), "androidx.compose.foundation.background"),
    (re.compile(r"\.shadow\s*\("), "androidx.compose.ui.draw.shadow"),
    (re.compile(r"\bBorderStroke\s*\("), "androidx.compose.foundation.BorderStroke"),
    (re.compile(r"\bBrush\."), "androidx.compose.ui.graphics.Brush"),
    (re.compile(r"\bColor(?:\s*\(|\.)"), "androidx.compose.ui.graphics.Color"),
    (re.compile(r"\bRoundedCornerShape\s*\("), "androidx.compose.foundation.shape.RoundedCornerShape"),
    (re.compile(r"\bCircleShape\b"), "androidx.compose.foundation.shape.CircleShape"),
    (re.compile(r"\bFontFamily\."), "androidx.compose.ui.text.font.FontFamily"),
    (re.compile(r"\bFontWeight\."), "androidx.compose.ui.text.font.FontWeight"),
    (re.compile(r"\bTextAlign\."), "androidx.compose.ui.text.style.TextAlign"),
    (re.compile(r"\bArrangement\."), "androidx.compose.foundation.layout.Arrangement"),
    (re.compile(r"\bAlignment\."), "androidx.compose.ui.Alignment"),
    (re.compile(r"\bSpacer\s*\("), "androidx.compose.foundation.layout.Spacer"),
    (re.compile(r"\.dp\b"), "androidx.compose.ui.unit.dp"),
    (re.compile(r"\.sp\b"), "androidx.compose.ui.unit.sp"),
]


def ensure_compose_imports(code: str, added_snippet: str) -> tuple[str, list[str]]:
    """Insert missing common Compose imports if referenced in newly inserted code."""
    existing_imports = set(re.findall(r"^\s*import\s+([A-Za-z0-9_.*]+)\s*$", code, re.M))
    existing_packages = {imp.rsplit(".", 1)[0] for imp in existing_imports if "." in imp}
    to_add = []
    for rx, fqcn in AUTO_IMPORTS:
        if not rx.search(added_snippet):
            continue
        pkg = fqcn.rsplit(".", 1)[0]
        if fqcn in existing_imports or f"{pkg}.*" in existing_imports:
            continue
        if fqcn not in to_add:
            to_add.append(fqcn)
    if not to_add:
        return code, []

    lines = code.splitlines(keepends=True)
    insert_at = 0
    for idx, line in enumerate(lines):
        s = line.strip()
        if s.startswith("package ") or s.startswith("import "):
            insert_at = idx + 1
        elif insert_at > 0 and s and not s.startswith("//"):
            break

    block = "".join(f"import {imp}\n" for imp in to_add)
    lines.insert(insert_at, block)
    return "".join(lines), to_add


def apply_patch_file(patch_path: str, originals: dict[str, str], modified: list[str], skipped: list[str], tag: str = "") -> tuple[int, int, str]:
    with open(patch_path, "r", encoding="utf-8") as f:
        data = json.load(f)

    summary = " ".join(str(data.get("summary", "UI edits")).splitlines()).strip() or "UI edits"
    summary = summary[:110]
    patches = data.get("patches", [])
    if not isinstance(patches, list) or not patches:
        skipped.append(f"{tag}{patch_path}: empty 'patches' array")
        return 0, 0, summary

    total = len(patches)
    applied = 0
    for idx, p in enumerate(patches, start=1):
        rel = str(p.get("file", "")).strip().replace("\\", "/")
        search = p.get("search", "")
        replace = p.get("replace", "")
        label = f"{tag}#{idx} ({rel})"
        if ".." in rel or not ALLOWED_PATH.match(rel):
            skipped.append(f"{label}: disallowed file path")
            continue
        if not os.path.isfile(rel):
            skipped.append(f"{label}: file does not exist")
            continue
        if not search:
            skipped.append(f"{label}: empty search snippet")
            continue

        with open(rel, "r", encoding="utf-8") as tf:
            content = tf.read()
        if rel not in originals:
            originals[rel] = content

        count = content.count(search)
        if count == 0:
            orig_count = originals[rel].count(search)
            if orig_count == 1:
                skipped.append(f"{label}: overlapped with an earlier patch in same file")
            else:
                skipped.append(f"{label}: search snippet not found (orig_count={orig_count})")
            continue
        if count > 1:
            skipped.append(f"{label}: search snippet matched {count} times (must be unique)")
            continue

        new_content = content.replace(search, replace, 1)
        if rel.endswith(".kt"):
            new_content, added_imps = ensure_compose_imports(new_content, replace)
            if added_imps:
                print(f"  Auto-added imports in {rel}: {', '.join(added_imps)}")

        with open(rel, "w", encoding="utf-8") as tf:
            tf.write(new_content)
        applied += 1
        print(f"Applied {tag}#{idx}/{total}: {rel}")
        if rel not in modified:
            modified.append(rel)

    return applied, total, summary


def extract_imports_block(path: str) -> str:
    if not os.path.isfile(path):
        return ""
    lines = open(path, encoding="utf-8").read().splitlines()
    res, started = [], False
    for line in lines[:220]:
        t = line.strip()
        if t.startswith("package ") or t.startswith("import "):
            started = True
            res.append(line)
        elif started and not t:
            continue
        elif started:
            break
    return "\n".join(res).strip()


def write_repair_md(out_path: str, title: str, errors: list[str], file_lines: dict[str, list[int]], skipped_notes: list[str], repo_slug: str, branch: str):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    fence = "```"
    out = [
        "# ЗАДАЧА НА ПОЧИНКУ ОШИБКИ (ОТПРАВЬ В DEEPSEEK / GEMINI / CHATGPT)",
        "",
        f"Проект: **chezokfi** (`{repo_slug}`, ветка `{branch}`).",
        f"Причина: **{title}**.",
        f"Верни **ТОЛЬКО один валидный блок `{fence}json`** с минимальным исправлением `search` -> `replace`, чтобы проект чисто скомпилировался.",
        "",
        "Правила ответа:",
        f"1. ТОЛЬКО один блок `{fence}json` — БЕЗ приветствий и лишнего текста.",
        "2. Формат:",
        f"{fence}json",
        '{"summary": "Краткое описание фикса", "patches": [{"file": "путь/к/файлу.kt", "search": "ТОЧНЫЕ строки ИЗ кода ниже (5–8 строк контекста)", "replace": "исправленный валидный Kotlin-код"}]}',
        fence,
        "3. `search` обязан дословно и уникально встречаться в файле ниже.",
        "4. Не ломай соседний код и воспроизведение. Не дублируй параметры в `copy(...)` и вызовах Composable.",
        "5. Разрешены только файлы `app/src/`, `ui/src/`, `krespot-*/src/`.",
        "",
    ]
    if errors:
        out.append("## Ошибки компилятора / GitHub Actions")
        out.append(fence)
        out.extend(errors[:30])
        out.append(fence)
        out.append("")
    if skipped_notes:
        out.append("## Пропущенные / конфликтующие патчи")
        for s in skipped_notes[:25]:
            out.append(f"- {s}")
        out.append("")

    shown_imports = set()
    if file_lines:
        out.append("## Свежий код вокруг ошибок (из текущего состояния репозитория)")
        for rel, line_nums in file_lines.items():
            if not os.path.isfile(rel):
                continue
            if rel not in shown_imports:
                imp = extract_imports_block(rel)
                if imp:
                    out.extend([f"### Импорты `{rel}`", f"{fence}kotlin", imp, fence, ""])
                    shown_imports.add(rel)
            lines = open(rel, encoding="utf-8").read().splitlines()
            seen_ranges = []
            for ln in sorted(set(line_nums))[:4]:
                sl = max(1, ln - 22)
                el = min(len(lines), ln + 22)
                if seen_ranges and sl <= seen_ranges[-1][1] + 4:
                    seen_ranges[-1] = (seen_ranges[-1][0], max(seen_ranges[-1][1], el))
                else:
                    seen_ranges.append((sl, el))
            for sl, el in seen_ranges:
                code = "\n".join(lines[sl - 1:el])
                out.extend([
                    f"Файл: `{rel}` (строки {sl}–{el})",
                    f"{fence}kotlin",
                    code,
                    fence,
                    ""
                ])

    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(out))
    print(f"Wrote AI repair prompt: {out_path} ({os.path.getsize(out_path)} bytes)")


def merge_pending_if_needed(patch_path: str) -> tuple[str, bool]:
    """
    If a previous patch failed compilation (pending.json exists, or last_error_for_ai.md
    exists alongside a previous patch_*.json) and the newly submitted patch is a small
    fix (<= 10 patches), auto-merge them so users never have to re-paste all 50+ patches!
    """
    try:
        new_data = json.load(open(patch_path, "r", encoding="utf-8"))
    except Exception:
        return patch_path, False

    new_patches = new_data.get("patches", [])
    if not isinstance(new_patches, list) or not new_patches or len(new_patches) > 10:
        return patch_path, False

    base_path = ""
    if os.path.isfile("ui_edits/pending.json"):
        base_path = "ui_edits/pending.json"
    elif os.path.isfile("ui_edits/last_error_for_ai.md"):
        candidates = sorted(
            p for p in glob.glob("ui_edits/patch_*.json")
            if os.path.abspath(p) != os.path.abspath(patch_path)
        )
        if candidates:
            base_path = candidates[-1]

    if not base_path:
        return patch_path, False

    try:
        base_data = json.load(open(base_path, "r", encoding="utf-8"))
    except Exception:
        return patch_path, False

    base_patches = base_data.get("patches", [])
    if not isinstance(base_patches, list) or not base_patches:
        return patch_path, False

    # Never merge a file with itself or tiny unrelated edits when base isn't a real patch
    merged_path = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "merged_pending_patch.json")
    base_summary = str(base_data.get("summary", "UI edits")).strip()
    fix_summary = str(new_data.get("summary", "AI fix")).strip()
    merged = {
        "summary": f"{base_summary[:75]} + fix: {fix_summary[:35]}",
        "patches": base_patches + new_patches,
    }
    with open(merged_path, "w", encoding="utf-8") as mf:
        json.dump(merged, mf, ensure_ascii=False, indent=2)
    print(f"Auto-merged pending patch ({base_path}: {len(base_patches)} patches) + fix ({patch_path}: {len(new_patches)} patches) -> {len(merged['patches'])} total!")
    return merged_path, True


def cmd_apply(args):
    originals = {}
    modified = []
    skipped = []
    total_applied = 0
    total_count = 0
    summaries = []
    used_pending = False

    if args.mode == "single":
        patch_path = args.patch_file.strip()
        if not patch_path:
            files = sorted(glob.glob("ui_edits/patch_*.json"))
            if not files:
                print("No patch_*.json files found.")
                return 0
            patch_path = files[-1]
        if not os.path.exists(patch_path):
            print(f"ERROR: Patch file not found: {patch_path}")
            return 1
        effective_patch_path, used_pending = merge_pending_if_needed(patch_path)
        a, t, s = apply_patch_file(effective_patch_path, originals, modified, skipped)
        total_applied += a
        total_count += t
        summaries.append(s)
        patch_files_used = [effective_patch_path]
    else:
        patch_files_used = sorted(glob.glob("ui_edits/active/*.json"))
        if not patch_files_used:
            print("No active UI patches found in ui_edits/active/.")
            if args.github_output:
                with open(args.github_output, "a", encoding="utf-8") as out:
                    out.write("applied=false\n")
                    out.write("active_count=0\n")
            return 0
        for pf in patch_files_used:
            tag = f"[{os.path.basename(pf)}] "
            a, t, s = apply_patch_file(pf, originals, modified, skipped, tag=tag)
            total_applied += a
            total_count += t
            summaries.append(s)

    print(f"\n=== PATCH REPORT: applied {total_applied}/{total_count}, skipped {len(skipped)} ===")
    for s in skipped:
        print(f"::warning::SKIPPED patch {s}")

    if args.skipped_file:
        with open(args.skipped_file, "w", encoding="utf-8") as sf:
            json.dump(skipped, sf, ensure_ascii=False, indent=2)

    if total_applied == 0 and args.mode == "single":
        write_repair_md(
            out_path="ui_edits/last_error_for_ai.md",
            title="Ни один патч из JSON не совпал с текущим кодом",
            errors=[],
            file_lines={},
            skipped_notes=skipped,
            repo_slug=args.repo,
            branch=args.branch,
        )
        return 2

    if args.mod_list:
        with open(args.mod_list, "w", encoding="utf-8") as mf:
            mf.write("\n".join(modified) + "\n")

    summary_text = summaries[0] if len(summaries) == 1 else f"Replayed {len(patch_files_used)} active UI packs"
    suffix = f" ({total_applied}/{total_count} applied, {len(skipped)} skipped)" if skipped else f" ({total_applied}/{total_count})"
    final_summary = f"{summary_text[:110]}{suffix}"

    if args.github_output:
        with open(args.github_output, "a", encoding="utf-8") as out:
            out.write(f"applied={'true' if total_applied > 0 else 'false'}\n")
            out.write(f"summary<<EOF_SUMMARY\n{final_summary}\nEOF_SUMMARY\n")
            out.write(f"patch_file={patch_files_used[-1] if patch_files_used else ''}\n")
            out.write(f"applied_count={total_applied}\n")
            out.write(f"skipped_count={len(skipped)}\n")
            out.write(f"active_count={len(patch_files_used)}\n")
            out.write(f"used_pending={'true' if used_pending else 'false'}\n")

    return 0


def cmd_report_error(args):
    errors = []
    file_lines: dict[str, list[int]] = {}
    if args.gradle_log and os.path.isfile(args.gradle_log):
        raw = open(args.gradle_log, encoding="utf-8", errors="replace").read()
        for line in raw.splitlines():
            if line.startswith("e: ") or "FAILURE:" in line or "What went wrong:" in line:
                errors.append(line.strip())
            m = re.search(r"e: file://.*?/((?:app|ui|krespot-[a-z]+)/src/[^\s:]+\.(?:kt|xml)):(\d+)", line)
            if m:
                rel, lno = m.group(1), int(m.group(2))
                file_lines.setdefault(rel, []).append(lno)

    skipped = []
    if args.skipped_file and os.path.isfile(args.skipped_file):
        try:
            skipped = json.load(open(args.skipped_file, encoding="utf-8"))
        except Exception:
            skipped = []

    write_repair_md(
        out_path="ui_edits/last_error_for_ai.md",
        title=args.title or "Ошибка компиляции после применения UI-патча",
        errors=errors,
        file_lines=file_lines,
        skipped_notes=skipped,
        repo_slug=args.repo,
        branch=args.branch,
    )
    return 0


def cmd_archive(args):
    src = args.patch_file.strip()
    if not src or not os.path.isfile(src):
        return 0
    os.makedirs("ui_edits/active", exist_ok=True)
    base = os.path.basename(src)
    if base == "merged_pending_patch.json":
        base = f"patch_merged_{time.strftime('%Y%m%d_%H%M%S')}.json"
    dst = os.path.join("ui_edits/active", base)
    if os.path.abspath(src) != os.path.abspath(dst):
        shutil.copy2(src, dst)
        print(f"Archived active UI patch: {dst}")
    return 0


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)

    p_apply = sub.add_parser("apply")
    p_apply.add_argument("--mode", choices=["single", "active"], default="single")
    p_apply.add_argument("--patch-file", default="")
    p_apply.add_argument("--mod-list", default="")
    p_apply.add_argument("--skipped-file", default="")
    p_apply.add_argument("--github-output", default="")
    p_apply.add_argument("--repo", default="CHEZ0K/chezokfi")
    p_apply.add_argument("--branch", default="main")

    p_err = sub.add_parser("report-error")
    p_err.add_argument("--gradle-log", default="")
    p_err.add_argument("--skipped-file", default="")
    p_err.add_argument("--title", default="")
    p_err.add_argument("--repo", default="CHEZ0K/chezokfi")
    p_err.add_argument("--branch", default="main")

    p_arc = sub.add_parser("archive")
    p_arc.add_argument("--patch-file", required=True)

    args = ap.parse_args()
    if args.cmd == "apply":
        sys.exit(cmd_apply(args))
    elif args.cmd == "report-error":
        sys.exit(cmd_report_error(args))
    elif args.cmd == "archive":
        sys.exit(cmd_archive(args))


if __name__ == "__main__":
    main()
