-- Support range scans by actual completion time and the public list by planned date.
CREATE INDEX idx_todo_guest_completed_at ON todo (guest_id, completed_at DESC, id DESC);
CREATE INDEX idx_todo_guest_planned_date ON todo (guest_id, planned_date, sort_order, id);
