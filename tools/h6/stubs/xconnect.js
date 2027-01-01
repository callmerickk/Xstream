export async function signedIn(req) { const h = String(req.headers.authorization || ''); if (!h.startsWith('Bearer u')) throw new Error('no'); return h.slice(7); }
