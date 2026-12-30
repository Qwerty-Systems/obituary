alter table templates drop constraint if exists templates_layout_check;
alter table templates add constraint templates_layout_check
  check (layout in ('classic','gallery','minimal','editorial','botanical','modern','heritage','celestial'));

insert into templates (name, category, layout, accent, font, tier) values
  ('Sunday Portrait', 'Classic', 'classic', '#6d4c41', 'serif', 1),
  ('Open Garden', 'Celebration', 'botanical', '#3f6b45', 'serif', 1),
  ('Quiet Horizon', 'Simple', 'minimal', '#36576a', 'sans', 1),
  ('The Chronicle', 'Editorial', 'editorial', '#2f3340', 'serif', 2),
  ('Golden Hour', 'Premium', 'modern', '#9b7726', 'serif', 2),
  ('Ancestral Oak', 'Traditional', 'heritage', '#4d5638', 'serif', 3),
  ('Night Sky', 'Contemporary', 'celestial', '#303a68', 'sans', 3),
  ('Family Mosaic', 'Celebration', 'gallery', '#7a4d73', 'sans', 2)
on conflict (name) do update set category=excluded.category, layout=excluded.layout,
  accent=excluded.accent, font=excluded.font, tier=excluded.tier;
