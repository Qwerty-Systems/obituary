update notification_templates
set in_app_enabled = true, updated_at = now()
where event in ('DLP-NOT005','DLP-NOT009','DLP-NOT027','DLP-NOT065');
