export const DATA_DIR = '/tmp/h6-data'; import fs from 'node:fs'; fs.mkdirSync(DATA_DIR, { recursive: true });
export const logEvent = (l, m) => console.log('LOG', l, m);
export const ROOT = '/tmp/t';
