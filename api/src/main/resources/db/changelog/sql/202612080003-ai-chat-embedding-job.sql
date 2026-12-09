-- AI Video Chat embedding sync (ADR-0044). The row is disabled; an admin enables it once the feature is rolled out.
INSERT INTO scheduled_job (name, cron, zone, enabled, description) VALUES
  ('ai-chat-embedding-sync', '0 */30 * * * *', 'Asia/Ho_Chi_Minh', FALSE, 'AI chat: embed new and changed videos');
