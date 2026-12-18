const test = require('node:test');
const assert = require('node:assert/strict');
const { scoreQuestion } = require('../src/priority');

test('higher wrong rate ranks above mastered question', () => {
  const now = 1_700_000_000_000;
  const startOfToday = now - 3600_000;
  const twoDaysAgo = now - 2 * 86400_000;

  const weak = { times_asked: 5, times_wrong: 4, last_asked_at: twoDaysAgo, last_correct_at: twoDaysAgo };
  const strong = { times_asked: 5, times_wrong: 0, last_asked_at: twoDaysAgo, last_correct_at: twoDaysAgo };

  assert.ok(scoreQuestion(weak, now, startOfToday) > scoreQuestion(strong, now, startOfToday));
});

test('questions answered correctly today sink below overdue questions', () => {
  const now = 1_700_000_000_000;
  const startOfToday = now - 3600_000;
  const weekAgo = now - 7 * 86400_000;

  const answeredToday = { times_asked: 3, times_wrong: 1, last_asked_at: now - 1000, last_correct_at: now - 1000 };
  const oldQuestion = { times_asked: 3, times_wrong: 0, last_asked_at: weekAgo, last_correct_at: weekAgo };

  assert.ok(scoreQuestion(oldQuestion, now, startOfToday) > scoreQuestion(answeredToday, now, startOfToday));
});

test('unseen questions receive a priority boost', () => {
  const now = 1_700_000_000_000;
  const startOfToday = now - 3600_000;

  const unseen = { times_asked: 0, times_wrong: 0, last_asked_at: 0, last_correct_at: 0 };
  const seenRecentRight = { times_asked: 4, times_wrong: 0, last_asked_at: now - 86400_000, last_correct_at: now - 86400_000 };

  assert.ok(scoreQuestion(unseen, now, startOfToday) > scoreQuestion(seenRecentRight, now, startOfToday));
});
