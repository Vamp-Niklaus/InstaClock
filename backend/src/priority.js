/**
 * Spaced-repetition priority formula shared with the Android client.
 */
function scoreQuestion(stat, nowMs, startOfTodayMs) {
  const timesAsked = stat ? stat.times_asked || 0 : 0;
  const timesWrong = stat ? stat.times_wrong || 0 : 0;
  const lastAskedAt = stat ? stat.last_asked_at || 0 : 0;
  const lastCorrectAt = stat ? stat.last_correct_at || 0 : 0;

  const wrongRate = (timesWrong + 1.0) / (timesAsked + 2.0);
  const daysSince =
    timesAsked === 0 || lastAskedAt === 0
      ? 30.0
      : Math.min(Math.max(0, (nowMs - lastAskedAt) / 86400000.0), 30.0);
  const neverAskedBonus = timesAsked === 0 ? 0.35 : 0.0;
  const sameDayCorrectPenalty = lastCorrectAt >= startOfTodayMs ? -2.0 : 0.0;

  return wrongRate * 0.6 + (daysSince / 30.0) * 0.4 + neverAskedBonus + sameDayCorrectPenalty;
}

module.exports = { scoreQuestion };
