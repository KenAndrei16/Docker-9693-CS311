const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { once } = require('node:events');
const path = require('node:path');
const grpc = require('@grpc/grpc-js');
const protoLoader = require('@grpc/proto-loader');

const protoDir = path.join(__dirname, '..', '..', 'proto');
const reservation = grpc.loadPackageDefinition(
  protoLoader.loadSync(
    ['reservation.proto', 'delete_reservation.proto'].map((file) => path.join(protoDir, file)),
    { keepCase: true, defaults: true },
  ),
).reservation;

// One fake backend serves all four services, so the gateway's routing and error mapping run end to end.
const fakeBackend = new grpc.Server();
const notFound = { code: grpc.status.NOT_FOUND, details: 'Reservation was not found.' };
fakeBackend.addService(reservation.CreateReservationService.service, {
  CreateReservation: ({ request }, done) => done(null, { id: 'r1', ...request }),
});
fakeBackend.addService(reservation.ReadReservationService.service, {
  ReadReservation: ({ request }, done) =>
    request.reservation_id === 'boom'
      ? done({ code: grpc.status.INTERNAL, details: 'secret database detail' })
      : done(null, { id: request.reservation_id, name: 'Ana', date: '2026-12-24' }),
});
fakeBackend.addService(reservation.UpdateReservationService.service, {
  UpdateReservation: ({ request }, done) => done(null, request),
});
fakeBackend.addService(reservation.DeleteReservationService.service, {
  DeleteReservation: ({ request }, done) =>
    request.reservation_id === 'missing' ? done(notFound) : done(null, { deleted: true }),
});

let gateway;
let baseUrl;

before(async () => {
  const port = await new Promise((resolve, reject) =>
    fakeBackend.bindAsync('127.0.0.1:0', grpc.ServerCredentials.createInsecure(), (err, p) =>
      err ? reject(err) : resolve(p),
    ),
  );
  for (const name of ['CREATE', 'READ', 'UPDATE', 'DELETE']) {
    process.env[`${name}_SERVICE_ADDRESS`] = `127.0.0.1:${port}`;
  }
  process.env.PORT = '0';
  gateway = require('../src/index.js');
  if (!gateway.listening) await once(gateway, 'listening');
  baseUrl = `http://127.0.0.1:${gateway.address().port}`;
});

after(() => {
  gateway.close();
  fakeBackend.forceShutdown();
});

const send = async (method, url, body) => {
  const res = await fetch(baseUrl + url, {
    method,
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
    body: typeof body === 'string' ? body : body && JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, headers: res.headers, body: text && JSON.parse(text) };
};

test('POST /reservations creates a reservation', async () => {
  const res = await send('POST', '/reservations', { name: 'Ana', date: '2026-12-24' });
  assert.equal(res.status, 201);
  assert.deepEqual(res.body, { id: 'r1', name: 'Ana', date: '2026-12-24' });
});

test('GET /reservations/:id reads a reservation', async () => {
  const res = await send('GET', '/reservations/abc');
  assert.equal(res.status, 200);
  assert.equal(res.body.id, 'abc');
});

test('PUT /reservations/:id uses the ID from the path, not the body', async () => {
  const res = await send('PUT', '/reservations/abc', { id: 'other', name: 'Ben', date: '2027-01-01' });
  assert.equal(res.status, 200);
  assert.deepEqual(res.body, { id: 'abc', name: 'Ben', date: '2027-01-01' });
});

test('DELETE /reservations/:id returns 204, or 404 when the service says not found', async () => {
  assert.equal((await send('DELETE', '/reservations/abc')).status, 204);
  const missing = await send('DELETE', '/reservations/missing');
  assert.equal(missing.status, 404);
  assert.deepEqual(missing.body, { error: 'Reservation was not found.' });
});

test('service failures return a generic 500 without internal details', async () => {
  const res = await send('GET', '/reservations/boom');
  assert.equal(res.status, 500);
  assert.doesNotMatch(res.body.error, /secret/);
});

test('bad requests are rejected before reaching a service', async () => {
  assert.equal((await send('POST', '/reservations', '{not json')).status, 400);
  assert.equal((await send('POST', '/reservations', [1, 2])).status, 400);
  assert.equal((await send('POST', '/reservations', 'x'.repeat(1_000_001))).status, 413);
  assert.equal((await send('GET', '/reservations/%E0')).status, 400);
  assert.equal((await send('GET', '/nope')).status, 404);
  assert.equal((await send('PATCH', '/reservations/abc')).status, 405);
  assert.equal((await send('GET', '/reservations')).status, 405);
});

test('CORS preflight is answered for the frontend', async () => {
  const res = await send('OPTIONS', '/reservations/abc');
  assert.equal(res.status, 204);
  assert.equal(res.headers.get('access-control-allow-origin'), '*');
  assert.match(res.headers.get('access-control-allow-methods'), /DELETE/);
});
