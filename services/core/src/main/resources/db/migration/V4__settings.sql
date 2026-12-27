create table settings (key text primary key, value text not null);
insert into settings values ('expiry_reminder_days','7'), ('archive_reminder_days','30'), ('sms_enabled','true'),
  ('sms_events','DLP-NOT024,DLP-NOT025,DLP-NOT042,DLP-NOT049,DLP-NOT050');
