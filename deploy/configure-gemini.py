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
from urllib.error import HTTPError, URLError


def validate_provider(key, opener=urlopen):
    endpoint = 'https://generativelanguage.googleapis.com/v1beta/models'
    headers = {'x-goog-api-key': key, 'Content-Type': 'application/json'}
    try:
        with opener(Request(endpoint + '?pageSize=1000', headers=headers), timeout=25) as response:
            models = json.load(response).get('models', [])
    except HTTPError as error:
        error.close()
        raise RuntimeError('No se pudieron listar los modelos (HTTP %d)' % error.code) from None
    except (TimeoutError, URLError):
        raise RuntimeError('No se pudo consultar la lista de modelos por un fallo de conexión o tiempo de espera') from None
    available = [m['name'].removeprefix('models/') for m in models
                 if 'generateContent' in m.get('supportedGenerationMethods', [])
                 and re.fullmatch(r'models/gemini-[a-z0-9.-]+', m.get('name', ''))
                 and not any(part in m['name'] for part in ('image', 'tts', 'live', 'native-audio', 'robotics'))]
    preferred = ['gemini-flash-lite-latest', 'gemini-flash-latest', 'gemini-2.5-flash-lite', 'gemini-2.5-flash']
    choices = [m for m in preferred if m in available]
    choices += sorted(m for m in available if 'flash' in m and m not in choices)
    if not choices:
        raise ValueError('La cuenta no devuelve modelos Flash de texto para generateContent')
    payload = {'contents': [{'parts': [{'text': 'Responde solamente OK.'}]}],
               'generationConfig': {'maxOutputTokens': 1024}}
    for model in choices[:3]:
        print('Comprobando %s (máximo 55 segundos)...' % model, flush=True)
        request = Request(endpoint + '/' + model + ':generateContent', headers=headers,
                          data=json.dumps(payload).encode(), method='POST')
        try:
            with opener(request, timeout=55) as response:
                result = json.load(response)
        except HTTPError as error:
            error.close()
            if error.code == 404:
                print('Modelo %s no disponible; comprobando otra opción.' % model)
                continue
            raise RuntimeError('Falló la generación de prueba con %s (HTTP %d)' % (model, error.code)) from None
        except TimeoutError:
            print('El modelo %s tardó demasiado; comprobando otra opción.' % model, flush=True)
            continue
        except URLError as error:
            if isinstance(error.reason, TimeoutError):
                print('El modelo %s agotó el tiempo de conexión; comprobando otra opción.' % model, flush=True)
                continue
            raise RuntimeError('No se pudo conectar con Gemini; revisa la conectividad de EC2') from None
        candidates = result.get('candidates', [])
        parts = candidates[0].get('content', {}).get('parts', []) if candidates else []
        if not any(p.get('text', '').strip() for p in parts if not p.get('thought')):
            raise ValueError('El proveedor no devolvió texto visible con ' + model)
        return model
    raise ValueError('Ninguno de los modelos probados respondió a tiempo y sin 404')


def configure(path=Path('/etc/syncpass/syncpass.env')):
    if os.geteuid() != 0:
        raise RuntimeError("Ejecuta con sudo en EC2")
    current = path.read_text()
    key = getpass.getpass('Clave Gemini existente (entrada oculta, no pegar en el chat): ').strip()
    if not re.fullmatch(r'[A-Za-z0-9_.-]{20,}', key):
        raise ValueError('Pega solamente el valor de la clave, sin el comando curl, comillas ni espacios')
    model = validate_provider(key)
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
    except (TimeoutError, URLError, OSError):
        print('Fallo de red o de acceso al archivo de configuración. No se completó la configuración.', file=sys.stderr)
        sys.exit(1)
