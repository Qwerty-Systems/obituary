alter table memorials drop constraint if exists memorials_layout_check;
alter table memorials add constraint memorials_layout_check
  check (layout is null or layout in ('classic','gallery','minimal','editorial','botanical','modern','heritage','celestial'));
