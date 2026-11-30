import React from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ScannerPage from './ScannerPage';
import type { Taller } from '../types';

type DecodeCallback = (result: { getText(): string } | null, err: unknown, ctl: { stop: () => void }) => void;
let decodeImpl: (cb: DecodeCallback) => Promise<{ stop: () => void }> = async () => ({ stop: vi.fn() });

vi.mock('@zxing/browser', () => ({
  BrowserQRCodeReader: class {
    async decodeFromVideoDevice(_device: unknown, _video: unknown, cb: DecodeCallback) {
      return decodeImpl(cb);
    }
  },
}));

beforeEach(() => { decodeImpl = async () => ({ stop: vi.fn() }); });
afterEach(() => cleanup());

const tallerSinGeo: Taller = {
  id: 1, title: 'Reciclaje', descripcion: '', area: '', comuna: '', unidadVecinal: '', direccion: '',
  fechaHora: '', docenteLider: '', cuposMaximos: 20, inscritos: 0, quorumPct: 0, image: '', asistentes: [],
};

const tallerConGeo: Taller = { ...tallerSinGeo, id: 2, latitud: -33.45, longitud: -70.66 };

it('guarda una marcación válida sin geocerca', async () => {
  const onAddAttendance = vi.fn().mockResolvedValue(undefined);
  render(React.createElement(ScannerPage, { talleres: [tallerSinGeo], onAddAttendance, isOfflineMode: false }));
  fireEvent.change(screen.getByLabelText('Taller'), { target: { value: '1' } });
  fireEvent.change(screen.getByLabelText('Código del participante'), { target: { value: 'SP1:11111111-1111-1111-1111-111111111111' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar marcación' }));
  await waitFor(() => expect(onAddAttendance).toHaveBeenCalledWith(1, { participante: 'SP1:11111111-1111-1111-1111-111111111111' }));
  expect(await screen.findByRole('status')).toHaveProperty('textContent', expect.stringContaining('Marcación guardada'));
});

it('muestra error cuando el código del participante es inválido', async () => {
  const onAddAttendance = vi.fn();
  render(React.createElement(ScannerPage, { talleres: [tallerSinGeo], onAddAttendance, isOfflineMode: false }));
  fireEvent.change(screen.getByLabelText('Taller'), { target: { value: '1' } });
  fireEvent.change(screen.getByLabelText('Código del participante'), { target: { value: 'codigo-malo' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar marcación' }));
  expect(await screen.findByRole('alert')).toHaveProperty('textContent', expect.stringContaining('QR de participante inválido'));
  expect(onAddAttendance).not.toHaveBeenCalled();
});

it('muestra el estado sin conexión', () => {
  render(React.createElement(ScannerPage, { talleres: [tallerSinGeo], onAddAttendance: vi.fn(), isOfflineMode: true }));
  expect(screen.getByText('Sin conexión')).toBeTruthy();
});

it('adjunta la ubicación GPS cuando el taller exige geocerca', async () => {
  const getCurrentPosition = vi.fn((resolve: PositionCallback) => resolve({
    coords: { latitude: -33.45, longitude: -70.66, accuracy: 8 },
  } as GeolocationPosition));
  Object.defineProperty(navigator, 'geolocation', { configurable: true, value: { getCurrentPosition } });
  const onAddAttendance = vi.fn().mockResolvedValue(undefined);
  render(React.createElement(ScannerPage, { talleres: [tallerConGeo], onAddAttendance, isOfflineMode: false }));
  fireEvent.change(screen.getByLabelText('Taller'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Código del participante'), { target: { value: 'SP1:11111111-1111-1111-1111-111111111111' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar marcación' }));
  await waitFor(() => expect(onAddAttendance).toHaveBeenCalledWith(2, {
    participante: 'SP1:11111111-1111-1111-1111-111111111111', latitud: -33.45, longitud: -70.66, precisionMetros: 8,
  }));
});

it('pide permiso de ubicación cuando el navegador lo rechaza', async () => {
  const getCurrentPosition = vi.fn((_resolve: PositionCallback, reject: PositionErrorCallback) =>
    reject({ code: 1, message: 'denegado' } as GeolocationPositionError));
  Object.defineProperty(navigator, 'geolocation', { configurable: true, value: { getCurrentPosition } });
  const onAddAttendance = vi.fn();
  render(React.createElement(ScannerPage, { talleres: [tallerConGeo], onAddAttendance, isOfflineMode: false }));
  fireEvent.change(screen.getByLabelText('Taller'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Código del participante'), { target: { value: 'SP1:11111111-1111-1111-1111-111111111111' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar marcación' }));
  expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Permite el acceso a la ubicación para acreditar en este taller.');
  expect(onAddAttendance).not.toHaveBeenCalled();
});

it('avisa cuando el dispositivo no ofrece GPS para un taller con geocerca', async () => {
  Object.defineProperty(navigator, 'geolocation', { configurable: true, value: undefined });
  const onAddAttendance = vi.fn();
  render(React.createElement(ScannerPage, { talleres: [tallerConGeo], onAddAttendance, isOfflineMode: false }));
  fireEvent.change(screen.getByLabelText('Taller'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Código del participante'), { target: { value: 'SP1:11111111-1111-1111-1111-111111111111' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar marcación' }));
  expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Este dispositivo no ofrece ubicación GPS.');
  expect(onAddAttendance).not.toHaveBeenCalled();
});

it('lee un QR por cámara y completa el código del participante', async () => {
  decodeImpl = async (cb) => {
    cb({ getText: () => 'SP1:22222222-2222-2222-2222-222222222222' }, null, { stop: vi.fn() });
    return { stop: vi.fn() };
  };
  render(React.createElement(ScannerPage, { talleres: [tallerSinGeo], onAddAttendance: vi.fn(), isOfflineMode: false }));
  fireEvent.click(screen.getByRole('button', { name: 'Leer código QR con cámara' }));
  await waitFor(() => expect(screen.getByLabelText('Código del participante')).toHaveProperty('value', 'SP1:22222222-2222-2222-2222-222222222222'));
  expect(await screen.findByRole('status')).toHaveProperty('textContent', 'Código leído. Revisa el taller y guarda la marcación.');
  expect(screen.getByRole('button', { name: 'Leer código QR con cámara' })).toBeTruthy();
});

it('avisa cuando no se puede abrir la cámara', async () => {
  decodeImpl = async () => { throw new Error('sin permiso'); };
  render(React.createElement(ScannerPage, { talleres: [tallerSinGeo], onAddAttendance: vi.fn(), isOfflineMode: false }));
  fireEvent.click(screen.getByRole('button', { name: 'Leer código QR con cámara' }));
  expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'No se pudo abrir la cámara. Revisa el permiso o ingresa el código manualmente.');
  expect(screen.getByRole('button', { name: 'Leer código QR con cámara' })).toBeTruthy();
});
