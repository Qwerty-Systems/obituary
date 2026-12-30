update notification_templates
set in_app_enabled = true, updated_at = now()
where event in (
  'DLP-NOT007','DLP-NOT008','DLP-NOT010','DLP-NOT013','DLP-NOT017','DLP-NOT020','DLP-NOT023',
  'DLP-NOT039','DLP-NOT040','DLP-NOT041','DLP-NOT043','DLP-NOT044',
  'DLP-NOT046','DLP-NOT047','DLP-NOT048','DLP-NOT051','DLP-NOT052','DLP-NOT053',
  'DLP-NOT054','DLP-NOT055','DLP-NOT057','DLP-NOT058','DLP-NOT059',
  'DLP-NOT060','DLP-NOT061','DLP-NOT062','DLP-NOT063'
);

update notification_templates
set email_enabled = true, updated_at = now()
where event in ('DLP-NOT060','DLP-NOT061');
