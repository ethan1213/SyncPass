#!/usr/bin/env python3
"""Configura una clave existente sin eco, después de validar el proveedor real."""
import getpass
import json
import os
from pathlib import Path
import re
import sys
import tempfile
from datetime import datetime, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError


def configure():
    if os.geteuid() != 0:
        raise RuntimeError("Ejecuta con sudo en EC2")
    path = Path('/etc/syncpass/syncpass.env')
    current = path.read_text()
    key = getpass.getpass('Clave Gemini existente (entrada oculta, no pegar en el chat): ').strip()
    if not re.fullmatch(r'[A-Za-z0-9_-]{20,}', key):
        raise ValueError('Formato de clave inválido')
    endpoint = 'https://generativelanguage.googleapis.com/v1beta/models'
    headers = {'x-goog-api-key': key, 'Content-Type': 'application/json'}
    with urlopen(Request(endpoint, headers=headers), timeout=25) as response:
        models = json.load(response).get('models', [])
    available = [m['name'].removeprefix('models/') for m in models
                 if 'generateContent' in m.get('supportedGenerationMethods', [])
                 and re.fullmatch(r'models/gemini-[a-z0-9.-]+', m.get('name', ''))]
    if not available:
        raise ValueError('La cuenta no devuelve modelos Gemini para generateContent')
    preferred = ['gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-2.0-flash']
    model = next((m for m in preferred if m in available), sorted(available)[0])
    payload = {'contents': [{'parts': [{'text': 'Responde solamente OK.'}]}],
               'generationConfig': {'maxOutputTokens': 128}}
    request = Request(endpoint + '/' + model + ':generateContent', headers=headers,
                      data=json.dumps(payload).encode(), method='POST')
    with urlopen(request, timeout=35) as response:
        result = json.load(response)
    candidates = result.get('candidates', [])
    if not candidates or not candidates[0].get('content', {}).get('parts'):
        raise ValueError('El proveedor no devolvió una generación válida')
    updated = current
    for name, value in [('GEMINI_API_KEY', key), ('GEMINI_MODEL', model)]:
        line = name + '=' + value
        pattern = r'^' + name + r'=.*$'
        updated = re.sub(pattern, lambda _: line, updated, flags=re.MULTILINE) if re.search(pattern, updated, re.MULTILINE) else updated.rstrip() + '\n' + line + '\n'
    backup = path.with_name('syncpass.env.backup-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
    backup.write_text(current)
    backup.chmod(0o600)
    fd, temporary = tempfile.mkstemp(prefix='syncpass-env-', dir=path.parent)
    try:
        with os.fdopen(fd, 'w') as stream:
            stream.write(updated)
        os.chmod(temporary, 0o600)
        os.replace(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)
    print('Proveedor validado; modelo configurado: ' + model)
    print('Configuración conservada con permisos privados. Reinicia syncpass-api.')


if __name__ == '__main__':
    try:
        configure()
    except HTTPError as error:
        print('Proveedor rechazó la prueba (HTTP %d). No se cambió la configuración.' % error.code, file=sys.stderr)
        sys.exit(1)
    except (ValueError, RuntimeError) as error:
        print(str(error) + '. No se cambió la configuración.', file=sys.stderr)
        sys.exit(1)
