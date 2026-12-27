#!/usr/bin/env python3
"""Extract deterministic REST route and authority WS handler manifests from hermes-agent source.

Uses only Python stdlib (ast/json/pathlib/re) so it runs offline in CI and Nix shells
without installing hermes-agent's Python dependencies.

Usage:
    scripts/extract-gateway-contract-surfaces.py <hermes-agent-root> <output-dir>
"""

from __future__ import annotations

import ast
import json
import re
import sys
from pathlib import Path

HTTP_DECORATORS = {"get", "post", "put", "patch", "delete", "head", "options"}
PARAM_RE = re.compile(r"\{[^}]+\}")


def normalize_path(path: str) -> str:
    """Normalize a FastAPI/Retrofit path template for route matching.

    - Ensures a single leading '/' and strips trailing '/' (except root '/').
    - Replaces '{foo}' or '{foo:path}' with '{}' so parameter naming differences don't false-fail.
    """
    p = "/" + path.strip().lstrip("/")
    p = re.sub(r"/{2,}", "/", p)
    if len(p) > 1 and p.endswith("/"):
        p = p[:-1]
    return PARAM_RE.sub("{}", p)


def join_prefix(prefix: str, path: str) -> str:
    if not prefix:
        return path
    p1 = prefix.rstrip("/")
    p2 = path.lstrip("/")
    if not p2:
        return p1 or "/"
    return f"{p1}/{p2}"


def const_str(node: ast.AST | None) -> str | None:
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return node.value
    return None


def extract_router_prefixes(tree: ast.Module) -> dict[str, str]:
    """Map router variable name -> APIRouter(prefix=...) string."""
    prefixes: dict[str, str] = {}
    for node in ast.walk(tree):
        if not isinstance(node, ast.Assign):
            continue
        if not isinstance(node.value, ast.Call):
            continue
        func = node.value.func
        func_name = func.id if isinstance(func, ast.Name) else (func.attr if isinstance(func, ast.Attribute) else None)
        if func_name != "APIRouter":
            continue
        prefix = ""
        for kw in node.value.keywords:
            if kw.arg == "prefix":
                val = const_str(kw.value)
                if val is not None:
                    prefix = val
        for target in node.targets:
            if isinstance(target, ast.Name):
                prefixes[target.id] = prefix
    return prefixes


def _extract_route_call(
    call: ast.Call,
    router_prefixes: dict[str, str],
    mount_prefix: str,
    rel: str,
    *,
    is_add_api_route: bool = False,
) -> list[dict[str, str]]:
    if not isinstance(call.func, ast.Attribute):
        return []
    attr = call.func.attr.lower()
    if is_add_api_route:
        if attr != "add_api_route":
            return []
    elif attr not in HTTP_DECORATORS and attr != "api_route":
        return []

    raw_path = const_str(call.args[0]) if call.args else None
    if raw_path is None:
        for kw in call.keywords:
            if kw.arg == "path":
                raw_path = const_str(kw.value)
    if raw_path is None:
        return []

    owner_name = call.func.value.id if isinstance(call.func.value, ast.Name) else ""
    router_prefix = router_prefixes.get(owner_name, "")
    full_path = join_prefix(mount_prefix, join_prefix(router_prefix, raw_path))
    norm = normalize_path(full_path)

    methods: list[str]
    if is_add_api_route or attr == "api_route":
        methods = []
        for kw in call.keywords:
            if kw.arg == "methods" and isinstance(kw.value, (ast.List, ast.Tuple, ast.Set)):
                for elt in kw.value.elts:
                    s = const_str(elt)
                    if s:
                        methods.append(s.upper())
        if not methods:
            methods = ["GET"]
    else:
        methods = [attr.upper()]

    return [
        {
            "method": method,
            "path": full_path if full_path.startswith("/") else "/" + full_path,
            "normalized_path": norm,
            "source": rel,
        }
        for method in methods
    ]


def extract_routes_from_file(py_file: Path, root: Path, mount_prefix: str = "") -> list[dict[str, str]]:
    try:
        source = py_file.read_text(encoding="utf-8")
        tree = ast.parse(source, filename=str(py_file))
    except (OSError, SyntaxError):
        return []

    rel = py_file.relative_to(root).as_posix()
    router_prefixes = extract_router_prefixes(tree)
    routes: list[dict[str, str]] = []

    for node in ast.walk(tree):
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            for dec in node.decorator_list:
                if isinstance(dec, ast.Call):
                    routes.extend(_extract_route_call(dec, router_prefixes, mount_prefix, rel))
        elif isinstance(node, ast.Call):
            routes.extend(
                _extract_route_call(node, router_prefixes, mount_prefix, rel, is_add_api_route=True)
            )
    return routes


def extract_all_rest_routes(root: Path) -> list[dict[str, str]]:
    routes: list[dict[str, str]] = []

    # 1. Core web server, routers, dashboard auth, memory oauth
    core_globs = [
        "hermes_cli/web_routers/*.py",
        "hermes_cli/web_server*.py",
        "hermes_cli/dashboard_auth/*.py",
        "hermes_cli/memory_oauth.py",
    ]
    seen_files: set[Path] = set()
    for pattern in core_globs:
        for path in sorted(root.glob(pattern)):
            if path.is_file() and path not in seen_files:
                seen_files.add(path)
                routes.extend(extract_routes_from_file(path, root))

    # 2. Dashboard plugins mounted at /api/plugins/<plugin_name>
    plugins_dir = root / "plugins"
    if plugins_dir.is_dir():
        for plugin_api in sorted(plugins_dir.glob("*/dashboard/plugin_api.py")):
            plugin_name = plugin_api.parent.parent.name
            routes.extend(extract_routes_from_file(plugin_api, root, mount_prefix=f"/api/plugins/{plugin_name}"))

    # Deduplicate by (method, normalized_path) keeping deterministic first source
    dedup: dict[tuple[str, str], dict[str, str]] = {}
    for route in sorted(routes, key=lambda r: (r["normalized_path"], r["method"], r["source"])):
        key = (route["method"], route["normalized_path"])
        dedup.setdefault(key, route)
    return list(dedup.values())


def extract_string_keys_from_dict_or_subscript(py_file: Path, target_funcs: set[str] | None = None) -> set[str]:
    """Extract WS method strings (containing a dot or 'ping') registered in handler dicts/assignments."""
    try:
        tree = ast.parse(py_file.read_text(encoding="utf-8"), filename=str(py_file))
    except (OSError, SyntaxError):
        return set()

    methods: set[str] = set()

    def scan_body(node: ast.AST) -> None:
        for child in ast.walk(node):
            if isinstance(child, ast.Dict):
                for key in child.keys:
                    s = const_str(key)
                    if s and (s == "ping" or ("." in s and " " not in s and not s.startswith("."))):
                        methods.add(s)
            elif isinstance(child, ast.Subscript) and isinstance(child.ctx, ast.Store):
                s = const_str(child.slice)
                if s and (s == "ping" or ("." in s and " " not in s and not s.startswith("."))):
                    methods.add(s)

    if target_funcs is None:
        scan_body(tree)
    else:
        for node in ast.walk(tree):
            if isinstance(node, ast.FunctionDef) and node.name in target_funcs:
                scan_body(node)
    return methods


def extract_authority_ws_methods(root: Path) -> list[str]:
    """Mirror gen_gateway_command_parity.py::_served_methods() via static AST."""
    methods: set[str] = {"profiles.list"}

    controls = root / "gateway" / "session_controls.py"
    if controls.is_file():
        methods |= extract_string_keys_from_dict_or_subscript(controls, target_funcs={"handlers"})
        # Follow `from gateway.<mod> import handlers as ...` inside session_controls.py
        tree = ast.parse(controls.read_text(encoding="utf-8"), filename=str(controls))
        for node in ast.walk(tree):
            if isinstance(node, ast.ImportFrom) and node.module and node.module.startswith("gateway."):
                if any(alias.name == "handlers" for alias in node.names):
                    mod_file = root / (node.module.replace(".", "/") + ".py")
                    if mod_file.is_file():
                        methods |= extract_string_keys_from_dict_or_subscript(mod_file, target_funcs={"handlers"})

    group_controls = root / "gateway" / "session_group_controls.py"
    if group_controls.is_file():
        tree = ast.parse(group_controls.read_text(encoding="utf-8"), filename=str(group_controls))
        for node in tree.body:
            if isinstance(node, ast.Assign):
                if any(isinstance(t, ast.Name) and t.id == "GROUP_METHODS" for t in node.targets):
                    if isinstance(node.value, ast.Dict):
                        for key in node.value.keys:
                            s = const_str(key)
                            if s:
                                methods.add(s)

    # Filter out non-RPC config/event keys that may appear in dict literals inside helper calls
    return sorted(m for m in methods if re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z0-9_]+)*", m))


def extract_legacy_fallback_policy(root: Path) -> dict[str, list[str]]:
    """Extract _SESSION_NAMESPACES, _SESSION_FALLBACK_ALLOWED, _PROCESS_GLOBAL from tui_gateway/ws_legacy_fallback.py."""
    policy: dict[str, list[str]] = {
        "session_namespaces": [],
        "session_fallback_allowed": [],
        "process_global": [],
    }
    fallback_file = root / "tui_gateway" / "ws_legacy_fallback.py"
    if not fallback_file.is_file():
        return policy
    tree = ast.parse(fallback_file.read_text(encoding="utf-8"), filename=str(fallback_file))
    mapping = {
        "_SESSION_NAMESPACES": "session_namespaces",
        "_SESSION_FALLBACK_ALLOWED": "session_fallback_allowed",
        "_PROCESS_GLOBAL": "process_global",
    }
    for node in tree.body:
        if not isinstance(node, ast.Assign):
            continue
        for target in node.targets:
            if not isinstance(target, ast.Name) or target.id not in mapping:
                continue
            val = node.value
            elts: list[ast.AST] = []
            if isinstance(val, (ast.Tuple, ast.List, ast.Set)):
                elts = list(val.elts)
            elif isinstance(val, ast.Call) and val.args and isinstance(val.args[0], (ast.Set, ast.List, ast.Tuple)):
                elts = list(val.args[0].elts)
            policy[mapping[target.id]] = sorted(s for e in elts if (s := const_str(e)))
    return policy


def main() -> int:
    if len(sys.argv) != 3:
        print(f"Usage: {sys.argv[0]} <hermes-agent-root> <output-dir>", file=sys.stderr)
        return 2

    root = Path(sys.argv[1]).resolve()
    out_dir = Path(sys.argv[2]).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    rest_routes = extract_all_rest_routes(root)
    authority_ws = extract_authority_ws_methods(root)
    fallback_policy = extract_legacy_fallback_policy(root)

    if len(rest_routes) < 100:
        print(f"ERROR: expected >= 100 REST routes, extracted only {len(rest_routes)}", file=sys.stderr)
        return 1
    if len(authority_ws) < 40:
        print(f"ERROR: expected >= 40 authority WS methods, extracted only {len(authority_ws)}", file=sys.stderr)
        return 1

    (out_dir / "rest-routes.json").write_text(
        json.dumps({"routes": rest_routes}, indent=2, sort_keys=False) + "\n",
        encoding="utf-8",
    )
    (out_dir / "authority-ws-methods.json").write_text(
        json.dumps({"methods": authority_ws, "legacy_fallback": fallback_policy}, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"Extracted {len(rest_routes)} REST routes and {len(authority_ws)} authority WS methods into {out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
