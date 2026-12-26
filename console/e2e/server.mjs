/**
 * Plays core for the end-to-end tests: the built console, and the answers in e2e/recorded.json, which come from a real
 * run (make console-recording).
 *
 * @author Ignacio Rodriguez Caro
 */
import { readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { extname, join, normalize } from 'node:path';

const KEY = 'the-key-of-the-tests';
const FILES = 'dist/console/browser';
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml' };
const recorded = JSON.parse(await readFile('e2e/recorded.json', 'utf8'));

/** Answers a request to the API as core does. */
function api(request, response, path) {
  const known = request.headers['x-api-key'] === KEY;
  const body = recorded.answers[path];
  const status = !known ? 401 : body === undefined ? 404 : 200;
  response.writeHead(status, { 'content-type': 'application/json' });
  response.end(status === 200 ? JSON.stringify(body) : '{}');
}

/** Answers with a file of the console. The policy is the one that core sends. */
async function file(response, path) {
  const name = path === '/' ? 'index.html' : normalize(path).replace(/^(\.\.[/\\])+/, '');
  try {
    const body = await readFile(join(FILES, name));
    response.writeHead(200, {
      'content-type': TYPES[extname(name)] ?? 'application/octet-stream',
      'content-security-policy': recorded.policy,
    });
    response.end(body);
  } catch {
    response.writeHead(404).end();
  }
}

createServer((request, response) => {
  const path = new URL(request.url, 'http://localhost').pathname;
  if (path.startsWith('/api/')) {
    api(request, response, path);
  } else {
    void file(response, path);
  }
}).listen(4300, '127.0.0.1');
