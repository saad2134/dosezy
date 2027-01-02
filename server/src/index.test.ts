import { test, describe, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { buildApp } from './index.js';
import { db } from './db/index.js';
import { caregivers, pairings, users } from './db/schema.js';
import { inArray } from 'drizzle-orm';
import { FastifyInstance } from 'fastify';

describe('Dosezy Server API Contract & Endpoints', () => {
  let app: FastifyInstance;

  before(async () => {
    app = await buildApp();
    await app.ready();
  });

  after(async () => {
    await app.close();
  });

  test('GET /health returns healthy status and version', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/health',
    });

    assert.equal(res.statusCode, 200);
    const body = JSON.parse(res.payload);
    assert.equal(body.status, 'ok');
    assert.equal(body.version, '1.0.0');
    assert.equal(body.service, 'dosezy-server');
  });

  test('GET /v1/caregiver/patients returns seeded patient summary', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/v1/caregiver/patients',
    });

    assert.equal(res.statusCode, 200);
    const body = JSON.parse(res.payload);
    assert.ok(Array.isArray(body));
    assert.ok(body.length > 0);
    assert.equal(body[0].userId, 'demo-patient-001');
    assert.equal(body[0].fullName, 'Eleanor Vance');
    assert.ok(typeof body[0].adherenceRate === 'number');
  });

  test('POST /v1/caregiver/pair generates a 6-character code for patient', async () => {
    const res = await app.inject({
      method: 'POST',
      url: '/v1/caregiver/pair',
      payload: {
        role: 'PATIENT',
        patientId: 'demo-patient-001',
      },
    });

    assert.equal(res.statusCode, 200);
    const body = JSON.parse(res.payload);
    assert.equal(typeof body.pairingCode, 'string');
    assert.equal(body.pairingCode.length, 6);
    assert.equal(body.status, 'PENDING');
  });

  test('POST /v1/sync performs delta-sync roundtrip', async () => {
    const now = new Date().toISOString();
    const res = await app.inject({
      method: 'POST',
      url: '/v1/sync',
      payload: {
        syncTimestamp: now,
        users: [],
        medicines: [],
        schedules: [],
      },
    });

    assert.equal(res.statusCode, 200);
    const body = JSON.parse(res.payload);
    assert.ok(body.syncTimestamp);
    assert.ok(Array.isArray(body.users));
    assert.ok(Array.isArray(body.medicines));
    assert.ok(Array.isArray(body.schedules));
  });

  test('POST /v1/schedules/:id/take marks dose as taken', async () => {
    const res = await app.inject({
      method: 'POST',
      url: '/v1/schedules/sched-2/take',
      payload: {
        takenTime: new Date().toISOString(),
        doseNotes: 'Test take from unit test',
      },
    });

    assert.equal(res.statusCode, 200);
    const body = JSON.parse(res.payload);
    assert.equal(body.status, 'TAKEN');
    assert.equal(body.doseNotes, 'Test take from unit test');
  });
});

describe('GET /v1/caregiver/patients/:patientId/stock-forecasts auth', () => {
  let app: FastifyInstance;
  const now = new Date().toISOString();
  const expiresAt = new Date(Date.now() + 3_600_000).toISOString();

  const patientA = 'auth-test-patient-a';
  const patientB = 'auth-test-patient-b';
  const cgUnpaired = 'auth-test-cg-unpaired';
  const cgPending = 'auth-test-cg-pending';
  const cgRestricted = 'auth-test-cg-restricted';
  const cgOtherPatient = 'auth-test-cg-other';
  const cgFull = 'auth-test-cg-full';
  const cgAdherence = 'auth-test-cg-adherence';
  const pairingIds = [
    'auth-test-pair-pending',
    'auth-test-pair-restricted',
    'auth-test-pair-other',
    'auth-test-pair-full',
    'auth-test-pair-adherence',
  ];
  const caregiverIds = [
    cgUnpaired,
    cgPending,
    cgRestricted,
    cgOtherPatient,
    cgFull,
    cgAdherence,
  ];

  before(async () => {
    app = await buildApp();
    await app.ready();

    db.insert(users).values([
      { id: patientA, fullName: 'Auth Patient A', createdAt: now, updatedAt: now },
      { id: patientB, fullName: 'Auth Patient B', createdAt: now, updatedAt: now },
    ]).onConflictDoNothing().run();

    db.insert(caregivers).values(
      caregiverIds.map((id) => ({
        id,
        email: `${id}@dosezy.test`,
        name: id,
        createdAt: now,
        updatedAt: now,
      })),
    ).onConflictDoNothing().run();

    db.insert(pairings).values([
      {
        id: 'auth-test-pair-pending',
        pairingCode: 'APEND1',
        patientId: patientA,
        caregiverId: cgPending,
        status: 'PENDING',
        sharingScope: 'FULL',
        expiresAt,
        createdAt: now,
      },
      {
        id: 'auth-test-pair-restricted',
        pairingCode: 'AREST1',
        patientId: patientA,
        caregiverId: cgRestricted,
        status: 'CONFIRMED',
        sharingScope: 'TIMELINE_ONLY',
        expiresAt,
        createdAt: now,
      },
      {
        id: 'auth-test-pair-other',
        pairingCode: 'AOTHR1',
        patientId: patientB,
        caregiverId: cgOtherPatient,
        status: 'CONFIRMED',
        sharingScope: 'FULL',
        expiresAt,
        createdAt: now,
      },
      {
        id: 'auth-test-pair-full',
        pairingCode: 'AFULL1',
        patientId: patientA,
        caregiverId: cgFull,
        status: 'CONFIRMED',
        sharingScope: 'FULL',
        expiresAt,
        createdAt: now,
      },
      {
        id: 'auth-test-pair-adherence',
        pairingCode: 'AADHR1',
        patientId: patientA,
        caregiverId: cgAdherence,
        status: 'CONFIRMED',
        sharingScope: 'ADHERENCE',
        expiresAt,
        createdAt: now,
      },
    ]).onConflictDoNothing().run();
  });

  after(async () => {
    db.delete(pairings).where(inArray(pairings.id, pairingIds)).run();
    db.delete(caregivers).where(inArray(caregivers.id, caregiverIds)).run();
    db.delete(users).where(inArray(users.id, [patientA, patientB])).run();
    await app.close();
  });

  test('stock-forecasts returns 401 when x-caregiver-id header is missing', async () => {
    const res = await app.inject({
      method: 'GET',
      url: `/v1/caregiver/patients/${patientA}/stock-forecasts`,
    });
    assert.equal(res.statusCode, 401);
  });

  test('stock-forecasts returns 401 when x-caregiver-id header is blank', async () => {
    const res = await app.inject({
      method: 'GET',
      url: `/v1/caregiver/patients/${patientA}/stock-forecasts`,
      headers: { 'x-caregiver-id': '   ' },
    });
    assert.equal(res.statusCode, 401);
  });

  test('stock-forecasts returns identical 403 body for unpaired, pending, wrong scope, other patient, and unknown patient', async () => {
    const unpaired = await app.inject({
      method: 'GET',
      url: `/v1/caregiver/patients/${patientA}/stock-forecasts`,
      headers: { 'x-caregiver-id': cgUnpaired },
    });
    assert.equal(unpaired.statusCode, 403);
    const expectedBody = JSON.parse(unpaired.payload);

    const cases = [
      { patientId: patientA, caregiverId: cgPending, label: 'PENDING pairing' },
      { patientId: patientA, caregiverId: cgRestricted, label: 'restricted sharingScope' },
      { patientId: patientA, caregiverId: cgOtherPatient, label: 'different patient pairing' },
      { patientId: 'non-existent-patient-xyz', caregiverId: cgFull, label: 'unknown patientId' },
    ];
    for (const c of cases) {
      const res = await app.inject({
        method: 'GET',
        url: `/v1/caregiver/patients/${c.patientId}/stock-forecasts`,
        headers: { 'x-caregiver-id': c.caregiverId },
      });
      assert.equal(res.statusCode, 403, c.label);
      assert.deepEqual(JSON.parse(res.payload), expectedBody, c.label);
    }
  });

  test('stock-forecasts returns 200 for CONFIRMED pairing with FULL scope', async () => {
    const res = await app.inject({
      method: 'GET',
      url: `/v1/caregiver/patients/${patientA}/stock-forecasts`,
      headers: { 'x-caregiver-id': cgFull },
    });
    assert.equal(res.statusCode, 200);
    assert.ok(Array.isArray(JSON.parse(res.payload)));
  });

  test('stock-forecasts returns 200 for CONFIRMED pairing with ADHERENCE scope', async () => {
    const res = await app.inject({
      method: 'GET',
      url: `/v1/caregiver/patients/${patientA}/stock-forecasts`,
      headers: { 'x-caregiver-id': cgAdherence },
    });
    assert.equal(res.statusCode, 200);
    assert.ok(Array.isArray(JSON.parse(res.payload)));
  });
});
