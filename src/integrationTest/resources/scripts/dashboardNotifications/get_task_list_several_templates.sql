INSERT INTO dbs.task_item_template
(id, task_name_en, hint_text_en, category_en, task_name_cy, hint_text_cy, category_cy, "template_name", "scenario_name", task_status_sequence, "role", task_order, created_at)
VALUES
(13001, 'task_one_en', 'hint_en', 'category_en', 'task_one_cy', 'hint_cy', 'category_cy', 'Template.One', 'scenario', array[1,2], 'CLAIMANT', 2, now()),
(13002, 'task_two_en', 'hint_en', 'category_en', 'task_two_cy', 'hint_cy', 'category_cy', 'Template.Two', 'scenario', array[1,2], 'CLAIMANT', 0, now()),
(13003, 'task_three_en', 'hint_en', 'category_en', 'task_three_cy', 'hint_cy', 'category_cy', 'Template.Three', 'scenario', array[1,2], 'CLAIMANT', 1, now());

INSERT INTO dbs.task_list
(id, task_item_template_id, reference, current_status, next_status, task_name_en, hint_text_en, task_name_cy, hint_text_cy, message_params, created_at, updated_at, updated_by)
VALUES
('5e0f6a52-63e8-4a2b-9d0c-000000000001', 13001, '1700000000000001', 1, 2, 'task_one_en', 'hint_en', 'task_one_cy', 'hint_cy', null, now(), null, 'Test'),
('5e0f6a52-63e8-4a2b-9d0c-000000000002', 13002, '1700000000000001', 1, 2, 'task_two_en', 'hint_en', 'task_two_cy', 'hint_cy', null, now(), null, 'Test'),
('5e0f6a52-63e8-4a2b-9d0c-000000000003', 13003, '1700000000000001', 1, 2, 'task_three_en', 'hint_en', 'task_three_cy', 'hint_cy', null, now(), null, 'Test');
