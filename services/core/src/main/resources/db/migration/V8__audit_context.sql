alter table audit_events
  add column actor_email text,
  add column actor_role text,
  add column outcome text not null default 'SUCCESS' check (outcome in ('SUCCESS','FAILURE')),
  add column source_ip text,
  add column user_agent text,
  add column request_method text,
  add column request_path text,
  add column request_id text,
  add column changes jsonb not null default '{}'::jsonb;

update audit_events a
set actor_email = u.email,
    actor_role = u.role
from users u
where u.id = a.actor_id;

create index audit_events_created_at_idx on audit_events (created_at desc, id desc);
