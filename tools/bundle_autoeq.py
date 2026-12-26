"""Build the offline library from an AutoEq checkout containing results and LICENSE."""
from pathlib import Path
import subprocess
import sys
from urllib.parse import unquote

def bundle(source, destination):
    results = source / 'results'
    version = subprocess.check_output(['git', '-C', source, 'rev-parse', 'HEAD'], text=True).strip()
    index, corpus = [], bytearray()
    for row in (results / 'README.md').read_text(encoding='utf-8').splitlines():
        if not row.startswith('- ['):
            continue
        name, path = row[3:-1].rsplit('](./', 1)
        folder = unquote(path)
        if (len(folder.split('/')) != 3 or Path(folder).name != name or
                any(x in ('', '.', '..') for x in folder.split('/')) or '\t' in folder):
            raise ValueError(row)
        raw = (results / folder / (name + ' ParametricEQ.txt')).read_bytes()
        if not raw.startswith(b'Preamp:') or b'Filter 1:' not in raw:
            raise ValueError(name)
        index.append(f'{folder}\t{len(corpus)}\t{len(raw)}\n')
        corpus.extend(raw)
    if not index:
        raise ValueError('Empty library')
    destination.mkdir(exist_ok=True, parents=True)
    (destination / 'models.tsv').write_text(''.join(index), encoding='utf-8')
    (destination / 'presets.txt').write_bytes(corpus)
    (destination / 'SOURCE.txt').write_text(
        f'AutoEq recommended parametric presets by Jaakko Pasanen and contributors\n'
        f'https://github.com/jaakkopasanen/AutoEq/tree/{version}/results\n'
        'The first path component credits the measurement provider. See AutoEq-LICENSE.txt.\n',
        encoding='utf-8')
    (destination / 'AutoEq-LICENSE.txt').write_bytes((source / 'LICENSE').read_bytes())
    print(f'{len(index)} recommended presets, {len(corpus)} bytes, source {version}')

if __name__ == '__main__':
    bundle(Path(sys.argv[1]).resolve(), Path(__file__).resolve().parents[1] /
           'app/src/main/assets/autoeq')
