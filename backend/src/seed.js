require('dotenv').config();
const fs = require('fs');
const mongoose = require('mongoose');
const { Question } = require('./models');
const { findMasterJsonPath, importQuestionsList } = require('./importer');

async function run() {
  const mongoUri = process.env.MONGODB_URI;
  const mongoDbName = (process.env.MONGODB_DB_NAME || 'instaclock').trim();
  if (!mongoUri) {
    console.error('Missing MONGODB_URI in backend/.env');
    process.exit(1);
  }
  const filePath = process.argv[2] || findMasterJsonPath();
  if (!filePath || !fs.existsSync(filePath)) {
    console.error('Question bank JSON file not found.');
    process.exit(1);
  }

  await mongoose.connect(mongoUri, { dbName: mongoDbName });
  const raw = JSON.parse(fs.readFileSync(filePath, 'utf8'));
  const questions = Array.isArray(raw) ? raw : raw.questions || [];
  const res = await importQuestionsList(Question, questions);
  console.log('Seed complete:', res);
  await mongoose.disconnect();
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});
