import { FastifyPluginAsync } from 'fastify';
import { pairingService } from '../services/pairingService.js';
import { realtimeService } from '../services/realtimeService.js';
import { stockForecastCoordinator } from '../services/adherenceStockForecastService.js';
import { PairingRequest } from '../types/api.js';
import crypto from 'crypto';

const FORECAST_FORBIDDEN_BODY = {
  error: 'FORBIDDEN',
  message: 'Not authorized to view forecasts for this patient.',
} as const;

function readCaregiverId(header: string | string[] | undefined): string | null {
  const raw = Array.isArray(header) ? header[0] : header;
  const trimmed = typeof raw === 'string' ? raw.trim() : '';
  return trimmed.length > 0 ? trimmed : null;
}

export const caregiverRoutes: FastifyPluginAsync = async (fastify) => {
  // Generate or redeem pairing code
  fastify.post<{ Body: PairingRequest }>('/v1/caregiver/pair', async (req, reply) => {
    const { pairingCode, role, patientId } = req.body || {};

    if (role === 'PATIENT' || (!pairingCode && patientId)) {
      // Patient initiates pairing: generate new code
      const response = await pairingService.createPairingCode(patientId);
      return reply.status(200).send(response);
    } else if (pairingCode) {
      // Caregiver redeems code
      const caregiverId = (req.headers['x-caregiver-id'] as string) || 'default-caregiver';
      const result = await pairingService.redeemPairingCode(pairingCode, caregiverId);

      if (!result.success) {
        return reply.status(400).send({
          error: 'PAIRING_FAILED',
          message: result.message,
        });
      }

      return reply.status(200).send({
        pairingCode,
        status: 'CONFIRMED',
        patientId: result.pairing?.patientId,
      });
    }

    return reply.status(400).send({
      error: 'INVALID_REQUEST',
      message: 'Provide patientId to generate code, or pairingCode to redeem.',
    });
  });

  // List monitored patients & adherence metrics
  fastify.get('/v1/caregiver/patients', async (req, reply) => {
    const caregiverId = req.headers['x-caregiver-id'] as string | undefined;
    const patients = await pairingService.getMonitoredPatients(caregiverId);
    return reply.status(200).send(patients);
  });

  // Optional probabilistic stock depletion forecasts for a patient (opaque medicine IDs only).
  // Fails closed: missing x-caregiver-id -> 401; unpaired, non-CONFIRMED, out-of-scope, or
  // unknown patientId -> identical 403 body so patient IDs cannot be enumerated.
  fastify.get<{ Params: { patientId: string } }>(
    '/v1/caregiver/patients/:patientId/stock-forecasts',
    async (req, reply) => {
      const caregiverId = readCaregiverId(req.headers['x-caregiver-id']);
      if (!caregiverId) {
        return reply.status(401).send({
          error: 'UNAUTHORIZED',
          message: 'Authentication required.',
        });
      }
      const { patientId } = req.params;
      if (!/^[A-Za-z0-9_.-]{1,64}$/.test(patientId)) {
        return reply.status(403).send(FORECAST_FORBIDDEN_BODY);
      }
      const { db } = await import('../db/index.js');
      const { pairings } = await import('../db/schema.js');
      const { and, eq } = await import('drizzle-orm');
      const link = db
        .select({ scope: pairings.sharingScope })
        .from(pairings)
        .where(
          and(
            eq(pairings.patientId, patientId),
            eq(pairings.caregiverId, caregiverId),
            eq(pairings.status, 'CONFIRMED'),
          ),
        )
        .get();
      if (!link || (link.scope !== 'FULL' && link.scope !== 'ADHERENCE')) {
        return reply.status(403).send(FORECAST_FORBIDDEN_BODY);
      }
      if (!stockForecastCoordinator.isEnabled()) {
        return reply.status(200).send([]);
      }
      try {
        const forecasts = await stockForecastCoordinator.forecastUser(patientId);
        return reply.status(200).send(forecasts);
      } catch {
        return reply.status(200).send(stockForecastCoordinator.getCachedForecasts(patientId));
      }
    },
  );

  // Server-Sent Events (SSE) stream for live updates
  fastify.get('/v1/caregiver/events', async (req, reply) => {
    const clientId = crypto.randomUUID();
    const caregiverId = req.headers['x-caregiver-id'] as string | undefined;

    reply.raw.setHeader('Content-Type', 'text/event-stream');
    reply.raw.setHeader('Cache-Control', 'no-cache');
    reply.raw.setHeader('Connection', 'keep-alive');
    reply.raw.flushHeaders();

    realtimeService.addClient(clientId, reply, caregiverId);
  });
};
