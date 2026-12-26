/**
 * Serves the replay as GitHub Pages does: only files, below the name of the repository.
 *
 * @author Ignacio Rodriguez Caro
 */
import { readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { basename, extname } from 'node:path';

const PREFIX = '/migra/';
const TYPES = {
  '.html': 'text/html',
  '.js': 'text/javascript',
  '.css': 'text/css',
  '.svg': 'image/svg+xml',
  '.json': 'application/json',
};

createServer((request, response) => {
  const path = new URL(request.url, 'http://localhost').pathname;
  const name = path === PREFIX ? 'index.html' : basename(path);
  const file = path === PREFIX + basename(path) || path === PREFIX ? readFile(`dist/replay/browser/${name}`) : null;
  Promise.resolve(file ?? Promise.reject(new Error('not below the prefix')))
    .then((body) => response.writeHead(200, { 'content-type': TYPES[extname(name)] ?? 'text/plain' }).end(body))
    .catch(() => response.writeHead(404).end());
}).listen(4301, '127.0.0.1');
