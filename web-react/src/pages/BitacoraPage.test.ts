import React from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import BitacoraPage from './BitacoraPage';
import { ApiHttpError, request } from '../clients/api';

const token = async () => 'token-demo';
let roles: string[] = ['admin'];
vi.mock('../auth/SessionProvider', () => ({ useSession: () => ({ getAccessTokenSilently: token }) }));
vi.mock('../hooks/useRoles', () => ({ useUserRoles: () => roles }));
vi.mock('../clients/api', async (original) => ({ ...await original<typeof import('../clients/api')>(), request: vi.fn() }));
vi.mock('wouter', () => ({ Link: ({ children, href }: { children: React.ReactNode; href: string }) => React.createElement('a', { href }, children) }));
const api = vi.mocked(request);
const originalCreateObjectURL = URL.createObjectURL;
const originalRevokeObjectURL = URL.revokeObjectURL;
beforeEach(() => { api.mockReset(); roles = ['admin']; });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); URL.createObjectURL = originalCreateObjectURL; URL.revokeObjectURL = originalRevokeObjectURL; });

it('publica una bitácora y consulta una respuesta con fuente por el mismo tallerId', async () => {
  api.mockImplementation(async (path, options) => {
    if (String(path).endsWith('/preguntas')) return { respuesta: 'Lavamos los envases.', fragmento: 2, cita: 'Lavamos los envases.' };
    if (options?.method === 'PUT') return { contenido: 'Separamos papel. Lavamos los envases.', resumen: 'Separamos papel.', fragmentos: ['Separamos papel.', 'Lavamos los envases.'] };
    return { contenido: 'Separamos papel.', resumen: 'Separamos papel.', fragmentos: ['Separamos papel.'] };
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  await waitFor(() => expect(screen.getByLabelText('Transcripción o apuntes')).toHaveProperty('value', 'Separamos papel.'));
  fireEvent.change(screen.getByLabelText('Transcripción o apuntes'), { target: { value: 'Separamos papel. Lavamos los envases.' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar y resumir' }));
  await waitFor(() => expect(api).toHaveBeenCalledWith('/api/eventos/42/bitacora', expect.objectContaining({ method: 'PUT', token: 'token-demo' })));
  fireEvent.change(screen.getByLabelText('Tu pregunta'), { target: { value: '¿Qué hacemos con los envases?' } });
  fireEvent.click(screen.getByRole('button', { name: 'Buscar respuesta' }));
  await waitFor(() => expect(api).toHaveBeenCalledWith('/api/eventos/42/bitacora/preguntas', expect.objectContaining({ method: 'POST', body: { pregunta: '¿Qué hacemos con los envases?' } })));
  expect(await screen.findByText('Fuente: fragmento 2 del contenido guardado.')).toBeTruthy();
});

it('exige consentimiento antes de activar el micrófono', async () => {
  api.mockResolvedValue({ contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(screen.getByRole('button', { name: 'Grabar audio local' }));
  expect(await screen.findByText('Confirma el consentimiento de las personas antes de grabar.')).toBeTruthy();
});

it('muestra un estado vacío cuando el equipo aún no publica la bitácora', async () => {
  api.mockImplementation(async (path) => {
    if (path.endsWith('/bitacora')) throw new ApiHttpError(404, 'Recurso ausente');
    return { grabado: false };
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  expect(await screen.findByText('Este taller aún no tiene bitácora.')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Buscar respuesta' })).toBeNull();
});

it('carga material de prueba al editor y lo publica solo cuando se confirma', async () => {
  api.mockImplementation(async (path, options) => {
    if (path.endsWith('/grabacion')) return { grabado: false };
    if (options?.method === 'PUT') return {
      resumen: 'Verificación en dos pasos.',
      fragmentos: ['Se activó la verificación en dos pasos.'],
    };
    throw new ApiHttpError(404, 'Aún no publicada');
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Cargar apuntes de prueba' }));
  expect(screen.getByLabelText('Transcripción o apuntes')).toHaveProperty('value', expect.stringContaining('Bitácora de prueba'));
  expect(api.mock.calls.some(([, options]) => options?.method === 'PUT')).toBe(false);
  fireEvent.click(screen.getByRole('button', { name: 'Guardar y resumir' }));
  expect(await screen.findByText('Verificación en dos pasos.')).toBeTruthy();
  expect(screen.getByText('Ver apuntes publicados y fuentes')).toBeTruthy();
});

it('prepara un borrador sin publicar y guarda la versión revisada', async () => {
  api.mockImplementation(async (path) => {
    if (path.endsWith('/borrador')) return { resumen: 'Separar papel.', origen: 'gemini' };
    return { contenido: 'Separamos papel.', resumen: 'Separar papel.', fragmentos: ['Separamos papel.'] };
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  await waitFor(() => expect(screen.getByLabelText('Transcripción o apuntes')).toHaveProperty('value', 'Separamos papel.'));
  fireEvent.click(screen.getByLabelText(/Autorizo enviar/));
  fireEvent.click(screen.getByRole('button', { name: 'Preparar borrador' }));
  const resumen = await screen.findByLabelText('Resumen para revisar');
  expect(api).toHaveBeenCalledWith('/api/eventos/42/bitacora/borrador', expect.objectContaining({
    body: { contenido: 'Separamos papel.', autorizaProveedor: true },
  }));
  expect(api.mock.calls.some(([, options]) => options?.method === 'PUT')).toBe(false);
  fireEvent.change(resumen, { target: { value: 'Clasificar el papel.' } });
  fireEvent.click(screen.getByRole('button', { name: 'Publicar bitácora' }));
  await waitFor(() => expect(api).toHaveBeenCalledWith('/api/eventos/42/bitacora', expect.objectContaining({
    method: 'PUT', body: { contenido: 'Separamos papel.', resumenRevisado: 'Clasificar el papel.' },
  })));
});

it('un participante sin permiso de edición solo ve el botón de actualizar', async () => {
  roles = ['participante'];
  api.mockImplementation(async (path) => {
    if (String(path).endsWith('/grabacion')) return { grabado: null };
    return { contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] };
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  expect(await screen.findByRole('button', { name: 'Actualizar bitácora' })).toBeTruthy();
  expect(screen.queryByLabelText('Transcripción o apuntes')).toBeNull();
  const llamadasPrevias = api.mock.calls.length;
  fireEvent.click(screen.getByRole('button', { name: 'Actualizar bitácora' }));
  await waitFor(() => expect(api.mock.calls.length).toBeGreaterThan(llamadasPrevias));
});

it('marca si el taller se grabó o no mediante el formulario', async () => {
  api.mockImplementation(async (path, options) => {
    if (String(path).endsWith('/grabacion') && options?.method === 'PUT') return { grabado: true, mensaje: 'Marcado como grabado.' };
    if (String(path).endsWith('/grabacion')) return { grabado: null };
    return { contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] };
  });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(await screen.findByLabelText('Sí'));
  await waitFor(() => expect(api).toHaveBeenCalledWith('/api/eventos/42/grabacion', expect.objectContaining({
    method: 'PUT', body: { grabado: true },
  })));
  expect(await screen.findByText('Marcado como grabado.')).toBeTruthy();
});

it('avisa cuando el navegador no admite dictado por voz', async () => {
  api.mockResolvedValue({ contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(screen.getByLabelText(/Confirmo que las personas presentes/));
  fireEvent.click(screen.getByRole('button', { name: 'Dictar en Chrome' }));
  expect(await screen.findByText('Este navegador no admite dictado. Puedes escribir o pegar la transcripción.')).toBeTruthy();
});

it('exige consentimiento antes de activar el dictado', async () => {
  api.mockResolvedValue({ contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Dictar en Chrome' }));
  expect(await screen.findByText('Confirma el consentimiento de las personas antes de activar el micrófono.')).toBeTruthy();
});

it('rechaza transcribir un audio de más de 4 MB sin llamar a la API', async () => {
  api.mockResolvedValue({ contenido: '', resumen: '', fragmentos: [] });
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  await screen.findByRole('button', { name: 'Cargar apuntes de prueba' });
  fireEvent.click(screen.getByLabelText(/Autorizo enviar/));
  const archivoGrande = new File([new Uint8Array(4 * 1024 * 1024 + 1)], 'audio.webm', { type: 'audio/webm' });
  fireEvent.change(screen.getByLabelText(/Archivo de audio/), { target: { files: [archivoGrande] } });
  const llamadasPrevias = api.mock.calls.length;
  fireEvent.click(await screen.findByRole('button', { name: 'Transcribir archivo' }));
  expect(await screen.findByText('Elige un audio de hasta 4 MB.')).toBeTruthy();
  expect(api.mock.calls.length).toBe(llamadasPrevias);
});

it('permite descargar una grabación local sin enviarla a la API', async () => {
  api.mockResolvedValue({ contenido: 'Notas.', resumen: 'Notas.', fragmentos: ['Notas.'] });
  const stopTrack = vi.fn();
  Object.defineProperty(navigator, 'mediaDevices', { configurable: true, value: { getUserMedia: vi.fn(async () => ({ getTracks: () => [{ stop: stopTrack }] })) } });
  class Recorder {
    static isTypeSupported() { return true; }
    state = 'inactive';
    mimeType = 'audio/webm';
    stream;
    ondataavailable = (_event: { data: Blob }) => {};
    onstop = () => {};
    constructor(stream: unknown) { this.stream = stream; }
    start() { this.state = 'recording'; }
    stop() { this.state = 'inactive'; this.ondataavailable({ data: new Blob(['demo'], { type: 'audio/webm' }) }); this.onstop(); }
  }
  vi.stubGlobal('MediaRecorder', Recorder);
  const create = vi.fn(() => 'blob:demo');
  const revoke = vi.fn();
  URL.createObjectURL = create;
  URL.revokeObjectURL = revoke;
  render(React.createElement(BitacoraPage, { tallerId: '42' }));
  fireEvent.click(screen.getByLabelText(/Confirmo que las personas presentes/));
  fireEvent.click(screen.getByRole('button', { name: 'Grabar audio local' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Detener grabación' }));
  expect(await screen.findByRole('link', { name: 'Descargar grabación' })).toHaveProperty('href', 'blob:demo');
  expect(stopTrack).toHaveBeenCalled();
  expect(api.mock.calls.some(([, options]) => options?.method === 'POST' || options?.method === 'PUT')).toBe(false);
});
