import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import SurveyPage from './SurveyPage';
import type { Taller } from '../types';

const taller: Taller = {
  id: 1, title: 'Reciclaje', descripcion: '', area: '', comuna: '', unidadVecinal: 'UV-3', direccion: '',
  fechaHora: '', docenteLider: '', cuposMaximos: 20, inscritos: 0, quorumPct: 0, image: '', asistentes: [],
};

afterEach(() => cleanup());

it('envía la encuesta con la calificación y utilidad seleccionadas', () => {
  const onAddSurvey = vi.fn();
  render(React.createElement(SurveyPage, { talleres: [taller], onAddSurvey, isOfflineMode: false }));

  fireEvent.click(screen.getAllByRole('button', { name: '★' })[2]);
  fireEvent.click(screen.getByRole('button', { name: 'Poco Útil' }));
  fireEvent.change(screen.getByPlaceholderText(/experiencia con los estudiantes/), { target: { value: 'Faltó tiempo' } });
  fireEvent.click(screen.getByRole('button', { name: 'Guardar encuesta de impacto' }));

  expect(onAddSurvey).toHaveBeenCalledWith(expect.objectContaining({
    tallerId: 1, rating: 3, utilidad: 'poco_util', comentario: 'Faltó tiempo', synced: true,
  }));
  expect(screen.getByText('¡Evaluación Registrada con Éxito!')).toBeTruthy();
  expect(screen.getByText(/servidor central de Vinculación/)).toBeTruthy();
});

it('usa un comentario por defecto y marca el registro como no sincronizado sin conexión', () => {
  const onAddSurvey = vi.fn();
  render(React.createElement(SurveyPage, { talleres: [taller], onAddSurvey, isOfflineMode: true }));

  fireEvent.click(screen.getByRole('button', { name: 'Guardar encuesta de impacto' }));

  expect(onAddSurvey).toHaveBeenCalledWith(expect.objectContaining({
    rating: 5, utilidad: 'muy_util', comentario: 'Sin comentarios adicionales', synced: false,
  }));
  expect(screen.getByText(/Room \/ SQLite/)).toBeTruthy();
});
