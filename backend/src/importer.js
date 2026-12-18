const fs = require('fs');
const path = require('path');

function findMasterJsonPath() {
  const candidates = [
    path.join(__dirname, '..', 'data', 'instaclock_topics_01_to_14_master.json'),
    path.join(__dirname, '..', '..', 'instaclock_topics_01_to_14_master.json'),
  ];
  for (const p of candidates) {
    if (fs.existsSync(p)) return p;
  }
  return null;
}

async function importQuestionsList(QuestionModel, questions) {
  if (!Array.isArray(questions) || questions.length === 0) {
    return { upserted: 0, modified: 0, total: 0 };
  }

  const ops = questions
    .filter((q) => q && q.id && q.prompt && Array.isArray(q.options) && q.options.length === 4)
    .map((q) => ({
      updateOne: {
        filter: { id: String(q.id) },
        update: {
          $set: {
            id: String(q.id),
            concept_id: q.concept_id || '',
            language: String(q.language || 'unknown').toLowerCase(),
            language_label: q.language_label || String(q.language || 'Unknown'),
            topic: String(q.topic || 'general'),
            tags: Array.isArray(q.tags) ? q.tags : [],
            difficulty: q.difficulty || 'easy',
            prompt: String(q.prompt),
            code_context: q.code_context || '',
            options: q.options.map(String),
            correct_index: Number(q.correct_index) || 0,
            explanation: q.explanation || '',
          },
        },
        upsert: true,
      },
    }));

  if (ops.length === 0) return { upserted: 0, modified: 0, total: 0 };
  const result = await QuestionModel.bulkWrite(ops, { ordered: false });
  return {
    upserted: result.upsertedCount || 0,
    modified: result.modifiedCount || 0,
    total: ops.length,
  };
}

async function seedIfEmpty(QuestionModel) {
  const existingCount = await QuestionModel.countDocuments();
  if (existingCount > 0) {
    return { skipped: true, existingCount };
  }
  const masterPath = findMasterJsonPath();
  if (!masterPath) {
    console.warn('No master question JSON found for auto-seeding.');
    return { skipped: true, existingCount: 0 };
  }
  const raw = JSON.parse(fs.readFileSync(masterPath, 'utf8'));
  const questions = Array.isArray(raw) ? raw : raw.questions || [];
  const res = await importQuestionsList(QuestionModel, questions);
  console.log(`Auto-seeded ${res.total} questions from ${path.basename(masterPath)}`);
  return res;
}

module.exports = { findMasterJsonPath, importQuestionsList, seedIfEmpty };
