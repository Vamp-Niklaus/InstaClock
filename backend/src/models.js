const mongoose = require('mongoose');

const QuestionSchema = new mongoose.Schema(
  {
    id: { type: String, required: true, unique: true, index: true },
    concept_id: { type: String, default: '' },
    language: { type: String, required: true, lowercase: true, index: true },
    language_label: { type: String, required: true },
    topic: { type: String, required: true, index: true },
    tags: { type: [String], default: [] },
    difficulty: { type: String, default: 'easy' },
    prompt: { type: String, required: true },
    code_context: { type: String, default: '' },
    options: { type: [String], required: true },
    correct_index: { type: Number, required: true, min: 0, max: 3 },
    explanation: { type: String, default: '' },
  },
  { timestamps: true }
);

const UserSchema = new mongoose.Schema(
  {
    email: { type: String, required: true, unique: true, lowercase: true, trim: true, index: true },
    name: { type: String, default: '' },
    google_id: { type: String, default: '' },
    password_hash: { type: String, default: '' },
    auth_provider: { type: String, default: 'google' },
    enabled_languages: {
      type: [String],
      default: ['cpp', 'python', 'go', 'javascript', 'java', 'c'],
    },
    last_login_at: { type: Date, default: Date.now },
  },
  { timestamps: true }
);

const QuestionStatSchema = new mongoose.Schema(
  {
    email: { type: String, required: true, lowercase: true, index: true },
    question_id: { type: String, required: true, index: true },
    times_asked: { type: Number, default: 0 },
    times_wrong: { type: Number, default: 0 },
    times_correct: { type: Number, default: 0 },
    last_asked_at: { type: Number, default: 0 },
    last_correct_at: { type: Number, default: 0 },
  },
  { timestamps: true }
);
QuestionStatSchema.index({ email: 1, question_id: 1 }, { unique: true });

const AttemptSchema = new mongoose.Schema(
  {
    client_attempt_id: { type: String, unique: true, sparse: true },
    email: { type: String, required: true, lowercase: true, index: true },
    question_id: { type: String, required: true, index: true },
    was_correct: { type: Boolean, required: true },
    chosen_index: { type: Number, default: -1 },
    answered_at: { type: Number, required: true },
  },
  { timestamps: true }
);

const Question = mongoose.model('Question', QuestionSchema);
const User = mongoose.model('User', UserSchema);
const QuestionStat = mongoose.model('QuestionStat', QuestionStatSchema);
const Attempt = mongoose.model('Attempt', AttemptSchema);

module.exports = { Question, User, QuestionStat, Attempt };
