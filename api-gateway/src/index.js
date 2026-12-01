const http = require('node:http');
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

const client = (service, addressVar) =>
  new reservation[service](process.env[addressVar], grpc.credentials.createInsecure());

const services = {
  create: client('CreateReservationService', 'CREATE_SERVICE_ADDRESS'),
  read: client('ReadReservationService', 'READ_SERVICE_ADDRESS'),
  update: client('UpdateReservationService', 'UPDATE_SERVICE_ADDRESS'),
  delete: client('DeleteReservationService', 'DELETE_SERVICE_ADDRESS'),
};

const grpcToHttp = {
  [grpc.status.INVALID_ARGUMENT]: 400,
  [grpc.status.NOT_FOUND]: 404,
  [grpc.status.ALREADY_EXISTS]: 409,
  [grpc.status.FAILED_PRECONDITION]: 409,
  [grpc.status.UNIMPLEMENTED]: 501,
  [grpc.status.UNAVAILABLE]: 503,
  [grpc.status.DEADLINE_EXCEEDED]: 504,
};

const MAX_BODY_BYTES = 1_000_000;

const httpError = (status, message) => Object.assign(new Error(message), { status });

const call = (service, method, request) =>
  new Promise((resolve, reject) => {
    service[method](request, { deadline: Date.now() + 5000 }, (err, response) =>
      err ? reject(err) : resolve(response),
    );
  });

async function readJson(req) {
  const chunks = [];
  let size = 0;
  // Keep draining past the limit so the 413 response can still be sent on this connection.
  for await (const chunk of req) {
    size += chunk.length;
    if (size <= MAX_BODY_BYTES) chunks.push(chunk);
  }
  if (size > MAX_BODY_BYTES) throw httpError(413, 'Request body is too large.');

  let body;
  try {
    body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } catch {
    throw httpError(400, 'Request body must be valid JSON.');
  }
  if (body === null || typeof body !== 'object' || Array.isArray(body)) {
    throw httpError(400, 'Request body must be a JSON object.');
  }
  return body;
}

async function route(req) {
  const match = new URL(req.url, 'http://gateway').pathname.match(/^\/reservations(?:\/([^/]+))?\/?$/);
  if (!match) throw httpError(404, 'Not found.');

  let id;
  try {
    id = match[1] && decodeURIComponent(match[1]);
  } catch {
    throw httpError(400, 'Reservation ID is not valid URL encoding.');
  }

  if (!id && req.method === 'POST') {
    return [201, await call(services.create, 'CreateReservation', await readJson(req))];
  }
  if (id && req.method === 'GET') {
    return [200, await call(services.read, 'ReadReservation', { reservation_id: id })];
  }
  if (id && req.method === 'PUT') {
    return [200, await call(services.update, 'UpdateReservation', { ...(await readJson(req)), id })];
  }
  if (id && req.method === 'DELETE') {
    await call(services.delete, 'DeleteReservation', { reservation_id: id });
    return [204];
  }
  throw httpError(405, 'Method not allowed.');
}

const server = http.createServer(async (req, res) => {
  // The frontend is served from another port, so browsers need CORS to call the gateway.
  res.setHeader('Access-Control-Allow-Origin', '*');
  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE',
      'Access-Control-Allow-Headers': 'Content-Type',
    });
    return res.end();
  }

  let status;
  let body;
  try {
    [status, body] = await route(req);
  } catch (err) {
    status = err.status ?? grpcToHttp[err.code] ?? 500;
    // gRPC 4xx details are written for callers; 5xx details can expose internals, so log them instead.
    body = { error: status < 500 ? err.details ?? err.message : 'The reservation service failed.' };
    if (status >= 500) console.error(`${req.method} ${req.url}:`, err.message);
  }

  if (body === undefined) {
    res.writeHead(status);
    return res.end();
  }
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body));
});

server.listen(process.env.PORT ?? 8080, () => {
  console.log(`API Gateway listening on port ${server.address().port}.`);
});

module.exports = server;
