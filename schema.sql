CREATE TABLE IF NOT EXISTS signal_messages (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  room_id TEXT NOT NULL,
  sender TEXT NOT NULL CHECK (sender IN ('viewer', 'camera')),
  target TEXT NOT NULL CHECK (target IN ('viewer', 'camera')),
  type TEXT NOT NULL CHECK (type IN ('offer', 'answer', 'candidate', 'control')),
  payload TEXT NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_signal_room_target_id
ON signal_messages (room_id, target, id);

CREATE INDEX IF NOT EXISTS idx_signal_created_at
ON signal_messages (created_at);
