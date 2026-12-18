require('dotenv').config();
const crypto = require('crypto');
const path = require('path');
const express = require('express');
const cors = require('cors');
const jwt = require('jsonwebtoken');
const mongoose = require('mongoose');

const { Question, User, QuestionStat, Attempt } = require('./models');
const { importQuestionsList, seedIfEmpty } = require('./importer');

const app = express();
app.use(cors());
app.use(express.json({ limit: '10mb' }));
app.use(express.static(path.join(__dirname, '..', 'public')));

const PORT = Number(process.env.PORT || 3000);
const JWT_SECRET = process.env.JWT_SECRET || 'instaclock-dev-secret-change-me';
const GOOGLE_CLIENT_ID = process.env.GOOGLE_CLIENT_ID || '';
const GOOGLE_CLIENT_SECRET = process.env.GOOGLE_CLIENT_SECRET || '';
const GOOGLE_AUTH_URI = process.env.GOOGLE_AUTH_URI || 'https://accounts.google.com/o/oauth2/auth';
const GOOGLE_TOKEN_URI = process.env.GOOGLE_TOKEN_URI || 'https://oauth2.googleapis.com/token';
const GOOGLE_REDIRECT_URI = process.env.GOOGLE_REDIRECT_URI || `http://localhost:${PORT}/api/auth/google/callback`;

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const hash = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${hash}`;
}

function verifyPassword(password, stored) {
  const [salt, key] = (stored || '').split(':');
  if (!salt || !key) return false;
  const derived = crypto.scryptSync(password, salt, 64);
  return crypto.timingSafeEqual(Buffer.from(key, 'hex'), derived);
}

function signSessionToken(user) {
  return jwt.sign({ email: user.email, name: user.name || '' }, JWT_SECRET, { expiresIn: '90d' });
}

function authMiddleware(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  if (!token) return res.status(401).json({ error: 'Missing authorization token' });
  try {
    req.auth = jwt.verify(token, JWT_SECRET);
    next();
  } catch (err) {
    return res.status(401).json({ error: 'Invalid or expired token' });
  }
}

const GITHUB_RELEASES_LATEST = 'https://github.com/Vamp-Niklaus/InstaClock/releases/latest';
let cachedRelease = null;
let cachedReleaseAt = 0;

async function resolveLatestRelease() {
  const now = Date.now();
  if (cachedRelease && now - cachedReleaseAt < 5 * 60 * 1000) {
    return cachedRelease;
  }
  try {
    const resp = await fetch(GITHUB_RELEASES_LATEST, { redirect: 'manual' });
    const location = resp.headers.get('location') || '';
    const match = location.match(/\/releases\/tag\/([^/?#]+)/);
    if (match && match[1]) {
      const tag = match[1];
      cachedRelease = {
        tag,
        releaseUrl: `https://github.com/Vamp-Niklaus/InstaClock/releases/tag/${tag}`,
        apkUrl: `https://github.com/Vamp-Niklaus/InstaClock/releases/download/${tag}/InstaClock-${tag}.apk`,
      };
      cachedReleaseAt = now;
      return cachedRelease;
    }
  } catch (err) {
    console.warn('Could not resolve latest GitHub release:', err.message);
  }
  return cachedRelease || {
    tag: null,
    releaseUrl: GITHUB_RELEASES_LATEST,
    apkUrl: GITHUB_RELEASES_LATEST,
  };
}

app.get('/api/latest-release', async (req, res) => {
  const info = await resolveLatestRelease();
  res.json(info);
});

app.get('/download/latest', async (req, res) => {
  const info = await resolveLatestRelease();
  res.redirect(info.apkUrl || GITHUB_RELEASES_LATEST);
});

app.get('/health', async (req, res) => {
  const dbReady = mongoose.connection.readyState === 1;
  const questionCount = dbReady ? await Question.countDocuments() : 0;
  res.json({ ok: true, dbReady, questionCount });
});

// Start Google OAuth using existing Web Client credentials from .env
app.get('/api/auth/google/start', (req, res) => {
  if (!GOOGLE_CLIENT_ID || !GOOGLE_CLIENT_SECRET) {
    return res.status(500).send('GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET must be set in backend/.env');
  }
  const requestedRedirect = String(req.query.app_redirect || 'instaclock://auth');
  const appRedirect = requestedRedirect.startsWith('instaclock://') ? requestedRedirect : 'instaclock://auth';
  const state = jwt.sign({ appRedirect, ts: Date.now() }, JWT_SECRET, { expiresIn: '15m' });

  const authUrl = new URL(GOOGLE_AUTH_URI);
  authUrl.searchParams.set('client_id', GOOGLE_CLIENT_ID);
  authUrl.searchParams.set('redirect_uri', GOOGLE_REDIRECT_URI);
  authUrl.searchParams.set('response_type', 'code');
  authUrl.searchParams.set('scope', 'openid email profile');
  authUrl.searchParams.set('access_type', 'online');
  authUrl.searchParams.set('prompt', 'select_account');
  authUrl.searchParams.set('state', state);

  res.redirect(authUrl.toString());
});

async function handleGoogleCallback(req, res) {
  try {
    const { code, state, error } = req.query;
    if (error) {
      return res.status(400).send(`Google sign-in cancelled or failed: ${String(error)}`);
    }
    if (!code) {
      return res.status(400).send('Missing authorization code from Google.');
    }

    let appRedirect = 'instaclock://auth';
    if (state) {
      try {
        const decodedState = jwt.verify(String(state), JWT_SECRET);
        if (decodedState && typeof decodedState.appRedirect === 'string' && decodedState.appRedirect.startsWith('instaclock://')) {
          appRedirect = decodedState.appRedirect;
        }
      } catch (_) {}
    }

    const body = new URLSearchParams({
      code: String(code),
      client_id: GOOGLE_CLIENT_ID,
      client_secret: GOOGLE_CLIENT_SECRET,
      redirect_uri: GOOGLE_REDIRECT_URI,
      grant_type: 'authorization_code',
    });

    const tokenResp = await fetch(GOOGLE_TOKEN_URI, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
    });
    const tokenData = await tokenResp.json();
    if (!tokenResp.ok || !tokenData.access_token) {
      return res.status(400).send(`Token exchange failed: ${JSON.stringify(tokenData)}`);
    }

    const userResp = await fetch('https://www.googleapis.com/oauth2/v2/userinfo', {
      headers: { Authorization: `Bearer ${tokenData.access_token}` },
    });
    const profile = await userResp.json();
    const email = (profile.email || '').toLowerCase().trim();
    if (!email) {
      return res.status(400).send('Could not retrieve Google account email.');
    }

    const user = await User.findOneAndUpdate(
      { email },
      {
        $set: {
          name: profile.name || email.split('@')[0],
          google_id: profile.id || '',
          auth_provider: 'google',
          last_login_at: new Date(),
        },
        $setOnInsert: {
          email,
          enabled_languages: ['cpp', 'python', 'go', 'javascript', 'java', 'c'],
        },
      },
      { upsert: true, new: true }
    );

    const sessionToken = signSessionToken(user);
    const deepLink = `${appRedirect}?token=${encodeURIComponent(sessionToken)}&email=${encodeURIComponent(
      user.email
    )}&name=${encodeURIComponent(user.name || '')}`;

    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.send(`<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>InstaClock Sign-In</title>
  <style>
    body { background: #0B0D14; color: #FFFFFF; font-family: system-ui, -apple-system, sans-serif; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 24px; }
    .card { background: #181D2B; border: 1px solid #262D3D; border-radius: 20px; padding: 24px; max-width: 380px; width: 100%; text-align: center; }
    h2 { margin: 0 0 8px; font-size: 20px; }
    p { color: #8E97A6; font-size: 14px; line-height: 1.5; margin: 0 0 20px; }
    a.btn { display: block; background: #FF4757; color: #FFFFFF; text-decoration: none; font-weight: 600; padding: 14px 20px; border-radius: 14px; }
  </style>
</head>
<body>
  <div class="card">
    <h2>Signed in as ${user.email}</h2>
    <p>Returning to InstaClock to sync your coding progress.</p>
    <a class="btn" href="${deepLink}">Open InstaClock</a>
  </div>
  <script>window.location.href = ${JSON.stringify(deepLink)};</script>
</body>
</html>`);
  } catch (err) {
    console.error('Google callback error:', err);
    res.status(500).send('Authentication error: ' + err.message);
  }
}

app.get('/api/auth/google/callback', handleGoogleCallback);
try {
  const configuredPath = new URL(GOOGLE_REDIRECT_URI).pathname;
  if (configuredPath && configuredPath !== '/api/auth/google/callback') {
    app.get(configuredPath, handleGoogleCallback);
  }
} catch (_) {}

// Optional email/password auth backed by MongoDB
app.post('/api/auth/email', async (req, res) => {
  try {
    const email = String(req.body.email || '').toLowerCase().trim();
    const password = String(req.body.password || '');
    if (!email || !email.includes('@') || password.length < 4) {
      return res.status(400).json({ error: 'Valid email and password (4+ chars) required.' });
    }
    let user = await User.findOne({ email });
    if (!user) {
      user = await User.create({
        email,
        name: email.split('@')[0],
        password_hash: hashPassword(password),
        auth_provider: 'email',
        enabled_languages: ['cpp', 'python', 'go', 'javascript', 'java', 'c'],
      });
    } else if (user.password_hash) {
      if (!verifyPassword(password, user.password_hash)) {
        return res.status(401).json({ error: 'Incorrect password for this account.' });
      }
      user.last_login_at = new Date();
      await user.save();
    } else {
      return res.status(409).json({ error: 'This email uses Google Sign-In. Please sign in with Google.' });
    }
    const token = signSessionToken(user);
    return res.json({
      token,
      email: user.email,
      name: user.name,
      enabled_languages: user.enabled_languages,
    });
  } catch (err) {
    return res.status(500).json({ error: err.message });
  }
});

app.get('/api/questions', async (req, res) => {
  try {
    const langParam = req.query.language ? String(req.query.language).toLowerCase() : null;
    const filter = langParam ? { language: langParam } : {};
    const questions = await Question.find(filter).select('-_id -__v -createdAt -updatedAt').lean();
    res.json({ version: '1.0.0', count: questions.length, questions });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/questions/import', async (req, res) => {
  try {
    const adminKey = process.env.IMPORT_ADMIN_KEY || '';
    if (adminKey && req.headers['x-admin-key'] !== adminKey) {
      return res.status(403).json({ error: 'Forbidden' });
    }
    const questions = Array.isArray(req.body) ? req.body : req.body.questions;
    const result = await importQuestionsList(Question, questions);
    res.json({ ok: true, ...result });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.get('/api/user/me', authMiddleware, async (req, res) => {
  const user = await User.findOne({ email: req.auth.email }).lean();
  if (!user) return res.status(404).json({ error: 'User not found' });
  const stats = await QuestionStat.find({ email: user.email }).select('-_id -__v').lean();
  res.json({
    email: user.email,
    name: user.name,
    enabled_languages: user.enabled_languages,
    stats_count: stats.length,
  });
});

app.put('/api/user/languages', authMiddleware, async (req, res) => {
  const langs = Array.isArray(req.body.enabled_languages)
    ? req.body.enabled_languages.map((l) => String(l).toLowerCase()).filter(Boolean)
    : [];
  if (langs.length === 0) {
    return res.status(400).json({ error: 'At least one language must remain enabled.' });
  }
  const user = await User.findOneAndUpdate(
    { email: req.auth.email },
    { $set: { enabled_languages: langs } },
    { new: true }
  );
  res.json({ ok: true, enabled_languages: user.enabled_languages });
});

// Bidirectional sync: upload offline attempts + language prefs, return authoritative stats & question bank
app.post('/api/sync', authMiddleware, async (req, res) => {
  try {
    const email = req.auth.email.toLowerCase();
    const user = await User.findOne({ email });
    if (!user) return res.status(404).json({ error: 'User not found' });

    const { attempts = [], enabled_languages = null, include_questions = false } = req.body || {};

    if (Array.isArray(enabled_languages) && enabled_languages.length > 0) {
      user.enabled_languages = enabled_languages.map((l) => String(l).toLowerCase());
      await user.save();
    }

    const syncedAttemptIds = [];
    for (const item of attempts) {
      if (!item || !item.question_id || !item.client_attempt_id) continue;
      const clientAttemptId = String(item.client_attempt_id);
      const qId = String(item.question_id);
      const wasCorrect = Boolean(item.was_correct);
      const answeredAt = Number(item.answered_at || Date.now());
      const chosenIndex = Number.isFinite(Number(item.chosen_index)) ? Number(item.chosen_index) : -1;

      const insertRes = await Attempt.updateOne(
        { client_attempt_id: clientAttemptId },
        {
          $setOnInsert: {
            client_attempt_id: clientAttemptId,
            email,
            question_id: qId,
            was_correct: wasCorrect,
            chosen_index: chosenIndex,
            answered_at: answeredAt,
          },
        },
        { upsert: true }
      );

      if (insertRes.upsertedCount > 0) {
        await QuestionStat.updateOne(
          { email, question_id: qId },
          {
            $inc: {
              times_asked: 1,
              times_wrong: wasCorrect ? 0 : 1,
              times_correct: wasCorrect ? 1 : 0,
            },
            $max: {
              last_asked_at: answeredAt,
              ...(wasCorrect ? { last_correct_at: answeredAt } : {}),
            },
          },
          { upsert: true }
        );
      }
      syncedAttemptIds.push(clientAttemptId);
    }

    const stats = await QuestionStat.find({ email })
      .select('question_id times_asked times_wrong times_correct last_asked_at last_correct_at -_id')
      .lean();

    const response = {
      ok: true,
      email: user.email,
      name: user.name || '',
      enabled_languages: user.enabled_languages,
      synced_attempt_ids: syncedAttemptIds,
      stats,
    };

    if (include_questions) {
      response.questions = await Question.find({}).select('-_id -__v -createdAt -updatedAt').lean();
    }

    res.json(response);
  } catch (err) {
    console.error('Sync error:', err);
    res.status(500).json({ error: err.message });
  }
});

async function start() {
  const mongoUri = process.env.MONGODB_URI;
  const mongoDbName = (process.env.MONGODB_DB_NAME || 'instaclock').trim();
  if (!mongoUri) {
    console.error('MONGODB_URI is required. Copy backend/.env.example to backend/.env and set your MongoDB URI.');
    process.exit(1);
  }
  await mongoose.connect(mongoUri, { dbName: mongoDbName });
  console.log(`Connected to MongoDB (db: ${mongoDbName}).`);
  await seedIfEmpty(Question);
  app.listen(PORT, () => {
    console.log(`InstaClock backend listening on http://localhost:${PORT}`);
    console.log(`Google OAuth callback registered for: ${GOOGLE_REDIRECT_URI}`);
  });
}

if (require.main === module) {
  start().catch((err) => {
    console.error('Failed to start backend:', err);
    process.exit(1);
  });
}

module.exports = { app };
