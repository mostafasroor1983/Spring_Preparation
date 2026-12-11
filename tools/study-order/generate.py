#!/usr/bin/env python3
"""Generate and validate the dependency-ordered study curriculum.

    python3 tools/study-order/generate.py           # validate, then write the generated files
    python3 tools/study-order/generate.py --check   # validate and fail if any generated file is stale (CI)

Outputs: <module>/STUDY-ORDER.md, package-info.java for every numbered package, STUDY-ROADMAP.md at the repo root.
Code dependencies are extracted from src/main/java; curriculum.py adds titles, concept prerequisites and checkpoints.
"""
import collections, glob, html, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import curriculum as C  # noqa: E402

NUM = re.compile(r'^p(\d{2})_[a-z0-9_]+$')
MARK = 'Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.'
errors = []


def err(msg):
    errors.append(msg)


# ------------------------------------------------------------------------------------------------ source model
def scan(mod):
    """Return (base package, {relpkg: [classes]}, {relpkg: set(relpkg deps)}, root classes, tests by relpkg)."""
    main = sorted(glob.glob(f'{ROOT}/{mod}/src/main/java/**/*.java', recursive=True))
    files = {}
    for f in main:
        t = open(f).read()
        files[f] = (re.search(r'^package\s+([\w.]+);', t, re.M).group(1), os.path.basename(f)[:-5], t)
    pkgs = sorted({p for p, _, _ in files.values()}, key=len)
    base = pkgs[0]
    while not all(p == base or p.startswith(base + '.') for p in pkgs):
        base = base.rsplit('.', 1)[0]
    rel = lambda p: '' if p == base else p[len(base) + 1:]
    classes = collections.defaultdict(list)
    fqn = {}
    for f, (p, c, _) in files.items():
        if c == 'package-info':
            continue
        classes[rel(p)].append(c)
        fqn[f'{p}.{c}'] = rel(p)
    known_pkgs = {base if r == '' else f'{base}.{r}': r for r in classes}
    deps = collections.defaultdict(set)
    for f, (p, c, t) in files.items():
        body = t[re.search(r'^package\s+[\w.]+;', t, re.M).end():]
        for tok in re.findall(r'\bcom\.fintech\.[\w.]+', body):
            segs = tok.split('.')
            for i in range(len(segs), 2, -1):
                head = '.'.join(segs[:i])
                if head in fqn or head in known_pkgs:
                    tgt = fqn.get(head, known_pkgs.get(head))
                    if tgt != rel(p):
                        deps[rel(p)].add(tgt)
                    break
    tests = collections.defaultdict(set)
    for f in glob.glob(f'{ROOT}/{mod}/src/test/java/**/*.java', recursive=True):
        t = open(f).read()
        p = re.search(r'^package\s+([\w.]+);', t, re.M).group(1)
        name = os.path.basename(f)[:-5]
        if not (name.endswith('Test') or name.endswith('Tests')):
            continue
        hit = set()
        if p.startswith(base + '.') and rel(p) in classes:
            hit.add(rel(p))
        for tok in re.findall(r'\bcom\.fintech\.[\w.]+', t):
            segs = tok.split('.')
            for i in range(len(segs), 2, -1):
                head = '.'.join(segs[:i])
                if head in fqn or head in known_pkgs:
                    hit.add(fqn.get(head, known_pkgs.get(head)))
                    break
        for h in hit:
            if h:
                tests[h].add(name)
    root_classes = sorted(classes.pop('', []))
    return base, dict(classes), deps, root_classes, tests


def test_names(mod):
    names = set()
    for f in glob.glob(f'{ROOT}/{mod}/src/test/java/**/*.java', recursive=True):
        t = open(f).read()
        names.add(os.path.basename(f)[:-5])
        names.update(re.findall(r'void\s+(\w+)\s*\(', t))
    return names


# ------------------------------------------------------------------------------------------------ curriculum model
def problems_curriculum():
    pk = []
    for d in sorted(os.listdir(f'{ROOT}/19-fintech-problems/problems')):
        m = re.match(r'(\d\d)-(.+)', d)
        if not m:
            continue
        readme = open(f'{ROOT}/19-fintech-problems/problems/{d}/README.md').read()
        title = re.search(r'^# P\d\d: (.+)$', readme, re.M).group(1).strip()
        approach = re.search(r'## Approach\s+(.+?)(?:\n\n|$)', readme, re.S).group(1).strip()
        first = re.split(r'(?<=[.!?])\s', approach)[0]
        code = re.search(r'p\d\d\w*/(\w+)\.java', readme).group(1)
        short = 'p' + m.group(1)
        concept = {f'{k}_' + _prob_slug(k): v for k, v in C.PROBLEM_CONCEPTS.get(short, {}).items()}
        pk.append(dict(pkg=f'{short}_{m.group(2).replace("-", "_")}', title=title, introduces=first,
                       concept=concept, checkpoint=f'Rewrite {code} from empty method bodies; {code}Test green in 30 minutes; '
                       f'answer the follow-ups in problems/{d}/README.md.'))
    stages = []
    for name, rng in C.PROBLEM_STAGES:
        stages.append((name, [p['pkg'] for p in pk if int(p['pkg'][1:3]) in rng]))
    return {'stages': stages, 'packages': pk}


def _prob_slug(short):
    for d in os.listdir(f'{ROOT}/19-fintech-problems/problems'):
        if d.startswith(short[1:] + '-'):
            return d[3:].replace('-', '_')
    raise KeyError(short)


def number_path(relpkg):
    return [int(NUM.match(s).group(1)) for s in relpkg.split('.')]


def label(relpkg):
    return '.'.join(f'{n:02d}' for n in number_path(relpkg))


# ------------------------------------------------------------------------------------------------ validation
def validate(mod, cur, src_pkgs, code, root_classes):
    declared = [p['pkg'] for p in cur['packages']]
    if len(set(declared)) != len(declared):
        err(f'{mod}: duplicate package in curriculum')
    for p in src_pkgs:
        if not all(NUM.match(s) for s in p.split('.')):
            err(f'{mod}: package "{p}" is not dependency-numbered (expected pNN_name at every level)')
    missing, extra = set(src_pkgs) - set(declared), set(declared) - set(src_pkgs)
    for p in sorted(missing):
        err(f'{mod}: package {p} exists in code but not in curriculum.py')
    for p in sorted(extra):
        err(f'{mod}: package {p} is in curriculum.py but has no classes')
    # contiguous, unique numbering per sibling level; listed in study order
    levels = collections.defaultdict(list)
    for p in declared:
        parent = p.rsplit('.', 1)[0] if '.' in p else ''
        levels[parent].append(number_path(p)[-1])
    for parent, nums in levels.items():
        if sorted(nums) != list(range(1, len(nums) + 1)):
            err(f'{mod}: numbering under "{parent or "module root"}" must be 01..{len(nums):02d} without gaps, got {sorted(nums)}')
    if declared != sorted(declared, key=number_path):
        err(f'{mod}: curriculum.py must list packages in study order')
    # every dependency points to an earlier package (no ancestors, no root)
    concept = {p['pkg']: p.get('concept', {}) for p in cur['packages']}
    for kind, edges in (('code', code), ('concept', {k: set(v) for k, v in concept.items()})):
        for a, bs in edges.items():
            for b in bs:
                if b == '':
                    err(f'{mod}: {a} depends on the module root package ({kind}); move the shared type into an early numbered package')
                    continue
                if b not in declared:
                    err(f'{mod}: {a} has {kind} prerequisite {b}, which is not a package')
                    continue
                if a not in declared:
                    continue                      # already reported as missing from curriculum.py / not numbered
                na, nb = number_path(a), number_path(b)
                if nb == na[:len(nb)]:
                    err(f'{mod}: {a} depends on its ancestor {b} ({kind}); ancestors are entry points, not prerequisites')
                    continue
                i = next(i for i in range(min(len(na), len(nb))) if na[i] != nb[i])
                if not nb[i] < na[i]:
                    err(f'{mod}: {a} -> {b} ({kind}) points forward: a prerequisite must have a lower number (cycle risk)')
    # stages: cover every package once, in order
    staged = [p for _, ps in cur['stages'] for p in ps]
    if staged != declared:
        err(f'{mod}: stages must list every package exactly once, in study order')
    # checkpoints reference real tests
    names = test_names(mod)
    for p in cur['packages']:
        for ident in re.findall(r'\b([A-Z]\w*Test|[a-z][a-zA-Z0-9]*_[a-zA-Z0-9_]*[A-Z][a-zA-Z0-9_]*|[a-z][a-zA-Z0-9]{24,})\b', p['checkpoint']):
            if ident.startswith('p') and NUM.match(ident.split('.')[0]):
                continue
            if ident not in names:
                err(f'{mod}: checkpoint of {p["pkg"]} mentions "{ident}", which is not a test class or method in this module')


# ------------------------------------------------------------------------------------------------ rendering
def mermaid(cur, code):
    ids = {p['pkg']: p['pkg'].replace('.', '_') for p in cur['packages']}
    out = ['```mermaid', 'flowchart LR']
    for name, ps in cur['stages']:
        out.append(f'  subgraph {re.sub(r"[^A-Za-z0-9]", "_", name)}["{name}"]')
        for p in ps:
            t = next(x for x in cur['packages'] if x['pkg'] == p)['title'].replace('"', "'")
            out.append(f'    {ids[p]}["{label(p)} {t}"]')
        out.append('  end')
    for a, bs in sorted(code.items()):
        for b in sorted(bs):
            if a in ids and b in ids:
                out.append(f'  {ids[b]} --> {ids[a]}')
    for p in cur['packages']:
        for b in sorted(p.get('concept', {})):
            if b not in code.get(p['pkg'], set()):
                out.append(f'  {ids[b]} -.-> {ids[p["pkg"]]}')
    out.append('```')
    return '\n'.join(out)


def study_order_md(mod, base, cur, classes, code, root_classes, tests):
    num = mod[:2]
    used_by = collections.defaultdict(set)
    for p in cur['packages']:
        for b in code.get(p['pkg'], set()) | set(p.get('concept', {})):
            used_by[b].add(p['pkg'])
    stage_of = {p: name for name, ps in cur['stages'] for p in ps}
    L = [f'# {mod}: study order', '', f'> {MARK}', '',
         f'Packages under `{base}` are numbered in dependency order: a package only builds on lower-numbered packages, '
         f'so reading them in number order never needs a concept you have not met. Convention and rules: '
         f'[STUDY-ROADMAP.md](../STUDY-ROADMAP.md).', '',
         f'**Module prerequisites:** ' + (', '.join(f'[{_moddir(m)}](../{_moddir(m)}/STUDY-ORDER.md)' for m in C.MODULE_PREREQS[num]) or 'none') + '.',
         '', '## Dependency graph', '',
         'Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. '
         'Dashed: concept prerequisite, declared in curriculum.py.', '', mermaid(cur, code), '',
         '## Packages', '',
         '| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |',
         '|---|---|---|---|---|---|---|---|']
    for p in cur['packages']:
        k = p['pkg']
        cd = ', '.join(f'`{label(b)}`' for b in sorted(code.get(k, set()), key=number_path)) or 'n/a'
        cc = '; '.join(f'`{label(b)}` ({w})' for b, w in sorted(p.get('concept', {}).items(), key=lambda kv: number_path(kv[0]))) or 'n/a'
        ub = ', '.join(f'`{label(b)}`' for b in sorted(used_by.get(k, set()), key=number_path)) or 'n/a'
        ts = ', '.join(f'`{t}`' for t in sorted(tests.get(k, set()))) or 'n/a'
        L.append(f'| {label(k)} | `{k}` | {p["title"]} | {p["introduces"]} | {cd} | {cc} | {ub} | {ts} |')
    L += ['', f'Module root `{base}`: ' + (', '.join(f'`{c}`' for c in root_classes) or 'no classes') +
          '. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.', '',
          '## Stages and checkpoints', '',
          'Finish every checkpoint in a stage before starting the next one: the next stage builds on it.', '']
    for i, (name, ps) in enumerate(cur['stages'], 1):
        L.append(f'### Stage {i}: {name}')
        L.append('')
        for k in ps:
            p = next(x for x in cur['packages'] if x['pkg'] == k)
            L.append(f'- [ ] **{label(k)} {p["title"]}** (`{k}`): {p["checkpoint"]}')
        L.append('')
    return '\n'.join(L).rstrip() + '\n'


def _moddir(num):
    return next(d for d in C.MODULES.keys() | {'19-fintech-problems'} if d.startswith(num + '-'))


def package_info(mod, base, cur, p, code, used_by, stage):
    k = p['pkg']
    e = lambda s: html.escape(s, quote=False)
    cd = ', '.join(sorted(code.get(k, set()), key=number_path)) or 'none'
    cc = '; '.join(f'{b} ({w})' for b, w in sorted(p.get('concept', {}).items())) or 'none'
    ub = ', '.join(sorted(used_by, key=number_path)) or 'none'
    return (f'/**\n * <b>{label(k)} {e(p["title"])}</b> ({mod}, stage: {e(stage)}).\n *\n'
            f' * <p>Introduces: {e(p["introduces"])}.</p>\n'
            f' * <p>Builds on (code): {e(cd)}. Builds on (concept): {e(cc)}.</p>\n'
            f' * <p>Used by: {e(ub)}.</p>\n'
            f' * <p>Checkpoint: {e(p["checkpoint"])}</p>\n *\n'
            f' * <p>{MARK} See {mod}/STUDY-ORDER.md.</p>\n */\npackage {base}.{k};\n')


def roadmap_md(summaries):
    L = ['# Study roadmap: dependency-ordered packages', '', f'> {MARK}', '',
         '## Numbering convention', '',
         '- Every package below a module\'s root package is named `pNN_topic`: `p` (Java identifiers cannot start with a digit), '
         'a two-digit number, an underscore and a lower-case topic, for example `com.fintech.integrity.p03_ledger`.',
         '- Numbers start at `01` under each parent and have no gaps, so file trees, IDEs, javadoc and `ls` all sort in study order.',
         '- Nested packages are numbered at every level and shown as dotted labels: `p02_payments.p05_strangler` is **02.05**.',
         '- The module root package holds only the entry point (`*Application`) and wiring such as `ClockConfig`. It may use any package; no package may use it.',
         '- Each numbered package has a `package-info.java` with its title, prerequisites, dependants and checkpoint, and each module has a `STUDY-ORDER.md`.',
         '- Each module has a `MISCONCEPTIONS.md` (myth, why it fails, minimal example, rule, proving test). The generator checks that every cited test exists.',
         '- Test-only harness packages outside the module root (`com.fintech.fixtures`, `com.fintech.eurekatest`, ...) stay unnumbered on purpose: they must sit outside component scanning.', '',
         '## Dependency rules (enforced)', '',
         '1. **A package depends only on lower-numbered packages.** At the first level where two package paths differ, the dependency has the lower number. '
         'Since every edge points backwards, the order is a topological sort of a DAG and a cycle is impossible.',
         '2. **Two kinds of edges, same rule.** Code edges (imports and fully-qualified references) are extracted from `src/main/java`. '
         'Concept edges ("you need idea X first") are declared in `tools/study-order/curriculum.py`.',
         '3. **No dependency on the module root or on an ancestor package.** Shared types move into an early numbered package instead.',
         '4. **Stages list every package once, in order**, and every test named in a checkpoint must exist.', '',
         'Enforcement: `PackageDagTest` (module 18, runs with `mvn test`) checks rules 1 and 3 and the naming on every build. '
         '`python3 tools/study-order/generate.py --check` (CI) also checks concept edges, stages and checkpoints, and fails if a generated file is stale.', '',
         '## Cycle analysis and refactoring', '',
         'The extracted package graphs were acyclic in all 21 modules before renumbering. Four edges pointed from a lower layer to a higher one; '
         'they would have forced a numbering where foundations depend on later topics, so they were refactored first:', '',
         '| Module | Problem | Fix |', '|---|---|---|',
         '| 02 | `service` used the web DTOs and the `error` package that also held the web exception handler | New `p02_domain` (`Payment`, `NewPayment`, domain exceptions). The web layer maps DTOs to commands and back. |',
         '| 03 | `api` used `SecurityConfig.rolesOf`, a static helper in the filter-chain configuration | Moved to `JwtService.rolesOf` in `p01_jwt`: both directions of the role/claim mapping live in the token layer. |',
         '| 07 | `idempotency` and `effects` imported `DuplicateKeys` from the module root, which (through component scanning) depends on everything | Extracted into the foundational `p01_support`. |',
         '| 14 | `payment` used `web.CorrelationIdFilter` | Not an inversion once ordered: `web` is propagation plumbing and became `p01_web`. |', '',
         'Modules that kept every class in their root package (09, 16, 17, 18, 20, 21) were split into numbered packages along the same rules. Single-target tests moved next to the package they exercise; cross-package scenario tests stay in the module root.', '',
         '## Cross-module stages', '',
         'Module numbers are already dependency-ordered: a module only lists lower-numbered modules as prerequisites. References to later modules in READMEs are forward pointers ("goes deeper later"), not prerequisites.', '']
    for name, mods, gate in C.MODULE_STAGES:
        L.append(f'### {name}')
        L.append('')
        L.append('| Module | Prerequisites | Package stages |')
        L.append('|---|---|---|')
        for m in mods:
            d = _moddir(m)
            pre = ', '.join(C.MODULE_PREREQS[m]) or 'none'
            L.append(f'| [{d}]({d}/STUDY-ORDER.md) | {pre} | {summaries[d]} |')
        L.append('')
        L.append(f'**Checkpoint before the next stage:** {gate}')
        L.append('')
    L += ['## Maintaining the order', '',
          '1. Add or move a class. If it needs a new topic, create the next `pNN_` package (or renumber, keeping 01..N contiguous).',
          '2. Add the package to `tools/study-order/curriculum.py` with its title, concept prerequisites, stage and checkpoint.',
          '3. Run `python3 tools/study-order/generate.py`. It refuses to write anything while a rule is violated.',
          '4. `mvn test` runs `PackageDagTest`; CI runs the generator with `--check`.']
    return '\n'.join(L).rstrip() + '\n'


# ------------------------------------------------------------------------------------------------ misconceptions docs
MISCONCEPTION_SECTIONS = ['## Misconceptions', '## Advanced topics made clear', '## Takeaway']


def validate_misconceptions(mod):
    """Every module has MISCONCEPTIONS.md with the required sections; every 'Proven by' citation is a real test."""
    path = f'{ROOT}/{mod}/MISCONCEPTIONS.md'
    if not os.path.exists(path):
        err(f'{mod}: MISCONCEPTIONS.md is missing')
        return
    text = open(path).read()
    for section in MISCONCEPTION_SECTIONS:
        if not re.search('^' + re.escape(section) + r'\b', text, re.M):
            err(f'{mod}/MISCONCEPTIONS.md: missing section "{section}"')
    methods = collections.defaultdict(set)
    for f in glob.glob(f'{ROOT}/{mod}/src/test/java/**/*.java', recursive=True):
        t = open(f).read()
        cls = os.path.basename(f)[:-5]
        methods[cls].update(re.findall(r'void\s+(\w+)\s*\(', t))
        for parent in re.findall(r'class\s+\w+\s+extends\s+(\w+)', t):   # inherited scenarios (e.g. Postgres* subclasses)
            methods[cls].add(f'<extends {parent}>')
    for _ in range(3):                                    # resolve inherited test methods (Postgres* subclasses)
        for cls in list(methods):
            for marker in [m for m in methods[cls] if m.startswith('<extends ')]:
                methods[cls] |= {m for m in methods.get(marker[9:-1], set()) if not m.startswith('<')}
    entries = re.findall(r'^### ', text, re.M)
    proven = re.findall(r'^\*\*Proven by:\*\*(.*)$', text, re.M)
    if len(proven) < len(entries) // 2:
        err(f'{mod}/MISCONCEPTIONS.md: only {len(proven)} of {len(entries)} entries cite a test; cite one wherever it exists')
    for line in proven:
        for ref in re.findall(r'`([A-Z]\w*)(?:\.(\w+))?`', line):
            cls, meth = ref
            if cls not in methods:
                err(f'{mod}/MISCONCEPTIONS.md cites test class {cls}, which does not exist')
            elif meth and meth not in methods[cls]:
                err(f'{mod}/MISCONCEPTIONS.md cites {cls}.{meth}, which does not exist')


# ------------------------------------------------------------------------------------------------ main
def main():
    check = '--check' in sys.argv
    outputs = {}
    summaries = {}
    allmods = dict(C.MODULES)
    allmods['19-fintech-problems'] = problems_curriculum()
    for mod in sorted(d for d in os.listdir(ROOT) if re.match(r'\d\d-', d)):
        if mod not in allmods:
            err(f'{mod}: no entry in curriculum.py')
            continue
        cur = allmods[mod]
        base, classes, code, root_classes, tests = scan(mod)
        validate(mod, cur, list(classes), code, root_classes)
        if errors:
            continue
        outputs[f'{mod}/STUDY-ORDER.md'] = study_order_md(mod, base, cur, classes, code, root_classes, tests)
        used_by = collections.defaultdict(set)
        for p in cur['packages']:
            for b in code.get(p['pkg'], set()) | set(p.get('concept', {})):
                used_by[b].add(p['pkg'])
        stage_of = {p: name for name, ps in cur['stages'] for p in ps}
        for p in cur['packages']:
            path = f'{mod}/src/main/java/{base.replace(".", "/")}/{p["pkg"].replace(".", "/")}/package-info.java'
            outputs[path] = package_info(mod, base, cur, p, code, used_by[p['pkg']], stage_of[p['pkg']])
        summaries[mod] = ' → '.join(f'{name} ({", ".join(label(x) for x in ps)})' for name, ps in cur['stages'])
    for mod in sorted(d for d in os.listdir(ROOT) if re.match(r'\d\d-', d)):
        validate_misconceptions(mod)
    if errors:
        print('Study-order rules violated:\n  ' + '\n  '.join(errors), file=sys.stderr)
        return 1
    outputs['STUDY-ROADMAP.md'] = roadmap_md(summaries)
    stale = []
    for rel, content in outputs.items():
        path = os.path.join(ROOT, rel)
        current = open(path).read() if os.path.exists(path) else None
        if current is not None and rel.endswith('package-info.java') and MARK not in current:
            print(f'refusing to overwrite hand-written {rel}', file=sys.stderr)
            return 1
        if current != content:
            stale.append(rel)
            if not check:
                os.makedirs(os.path.dirname(path), exist_ok=True)
                open(path, 'w').write(content)
    if check and stale:
        print('Generated study-order files are stale; run python3 tools/study-order/generate.py:\n  ' + '\n  '.join(stale), file=sys.stderr)
        return 1
    print(f'{"checked" if check else "generated"} {len(outputs)} files ({len(stale)} {"stale" if check else "updated"})')
    return 0


if __name__ == '__main__':
    sys.exit(main())
