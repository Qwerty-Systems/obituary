insert into templates (name, category, layout, accent, font, tier) values
  ('Heritage',  'Traditional', 'classic', '#5b4b3a', 'serif', 1),
  ('Stillness', 'Simple',      'minimal', '#2f4858', 'sans',  1),
  ('Garden',    'Celebration', 'gallery', '#3f6b45', 'serif', 2),
  ('Gold',      'Premium',     'gallery', '#8a6d1d', 'serif', 3);

-- PLACEHOLDER prices and limits: the URS gives none. Edit in the admin screen.
insert into packages (code, name, price_kes, template_tier, max_photos, max_videos, storage_mb, access_days, archive_days, kind) values
  ('BASIC',    'Basic',    1000, 1, 10,  0,  100,  30,    0, 'PUBLICATION'),
  ('STANDARD', 'Standard', 2500, 2, 50,  3,  1000, 180, 365, 'PUBLICATION'),
  ('PREMIUM',  'Premium',  5000, 3, 200, 10, 5000, 365, 1825, 'PUBLICATION'),
  ('ARCHIVE1', 'Archive 1 year',  1500, 3, 0, 0, 0, 0, 365,  'ARCHIVE'),
  ('ARCHIVE5', 'Archive 5 years', 5000, 3, 0, 0, 0, 0, 1825, 'ARCHIVE');
