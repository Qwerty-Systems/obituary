insert into settings(key, value) values
  ('retention_days', '365'),
  ('archive_restore_mode', 'ADMIN_APPROVAL')
on conflict (key) do nothing;

alter table payments add column list_price_kes int;
alter table payments add column credit_kes int not null default 0 check (credit_kes >= 0);
alter table payments add column upgrade_from_package_id uuid references packages(id);
update payments p set list_price_kes = coalesce(pkg.price_kes, p.amount_kes)
from packages pkg where pkg.id = p.package_id and p.list_price_kes is null;
update payments set list_price_kes = amount_kes where list_price_kes is null;
alter table payments alter column list_price_kes set not null;
alter table payments add constraint payments_list_price_nonnegative check (list_price_kes >= 0);

alter table memorials add column purged_at timestamptz;
alter table memorials add column retention_expires_at timestamptz;
alter table memorials add column archive_package_id uuid references packages(id);
update memorials m set archive_package_id = (
  select pay.package_id from payments pay join packages p on p.id=pay.package_id
  where pay.memorial_id=m.id and pay.status='SUCCEEDED' and p.kind='ARCHIVE'
  order by pay.created_at desc limit 1
)
where m.preservation='ARCHIVED' and m.archive_ends_at > now();
alter table memorials drop constraint if exists memorials_state_check;
alter table memorials add constraint memorials_state_check
  check (state in ('DRAFT','READY','PUBLISHED','SUSPENDED','UNPUBLISHED','EXPIRED','PURGED'));
update memorials m set retention_expires_at = greatest(
  coalesce(m.access_ends_at, '-infinity'::timestamptz),
  coalesce(m.archive_ends_at, '-infinity'::timestamptz)
) + make_interval(days => 365)
where m.state='EXPIRED' and m.purged_at is null
  and (m.access_ends_at is not null or m.archive_ends_at is not null);

create table restore_requests (
  id uuid primary key default gen_random_uuid(),
  memorial_id uuid not null references memorials(id) on delete cascade,
  user_id uuid not null references users(id) on delete cascade,
  message text not null default '',
  status text not null default 'PENDING' check (status in ('PENDING','APPROVED','REJECTED')),
  requested_at timestamptz not null default now(),
  reviewed_by uuid references users(id) on delete set null,
  reviewed_at timestamptz,
  review_note text
);
create unique index restore_requests_one_pending
  on restore_requests(memorial_id) where status='PENDING';

create table notification_templates (
  event text primary key,
  name text not null,
  subject text not null,
  body text not null,
  sms_body text not null default '',
  email_enabled boolean not null default true,
  in_app_enabled boolean not null default true,
  sms_enabled boolean not null default false,
  updated_at timestamptz not null default now()
);

insert into notification_templates(event, name, subject, body, sms_enabled) values
  ('DLP-NOT002', 'Account created', 'Welcome to Digital Legacy', 'Welcome to Digital Legacy, {{name}}. Your account has been created.', false),
  ('DLP-NOT019', 'Memorial published', 'Memorial published', 'The memorial for {{name}} is live: {{url}}', false),
  ('DLP-NOT024', 'Memorial expiring', 'Public access ends soon', 'Public access to {{name}}''s memorial ends on {{date}}.', true),
  ('DLP-NOT025', 'Memorial expired', 'Public access has ended', 'The memorial for {{name}} is no longer publicly accessible. Log in to review its status.', true),
  ('DLP-NOT026', 'Memorial shared', 'In memory of {{name}}', '{{message}} {{url}}', false),
  ('DLP-NOT032', 'New tribute', 'New tribute', '{{name}} left a tribute on {{memorial}}''s memorial.', false),
  ('DLP-NOT042', 'Archive expiring', 'Archive period ending', 'The archive for {{name}} ends on {{date}}. Extend it to keep preserving it.', true),
  ('DLP-NOT049', 'Payment successful', 'Payment received', 'We received KES {{amount}}. Receipt: {{receipt}}', true),
  ('DLP-NOT050', 'Payment failed', 'Payment unsuccessful', 'Your payment of KES {{amount}} was not completed. You can try again.', true)
on conflict (event) do nothing;

update notification_templates set sms_body=body where sms_enabled;

alter table notifications add column sms_body text not null default '';
alter table notifications drop constraint if exists notifications_channel_check;
alter table notifications add constraint notifications_channel_check check (channel in ('EMAIL','IN_APP','SMS'));
