// H6 check: the private-space page (web/x) from branch duet-hub-0983, with its real guest.js, on this machine only.
import express from 'express';
const G = await import('./src/guest.js');
const app = express(); app.set('trust proxy', 1); app.use(express.json({ limit: '1mb' })); G.mountGuest(app);
app.listen(8799, () => console.log('up'));
