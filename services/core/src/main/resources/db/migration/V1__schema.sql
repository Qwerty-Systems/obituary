create table users (
  id            uuid primary key default gen_random_uuid(),
  subject       text not null unique,
  email         text not null,
  full_name     text not null default '',
  mobile        text,
  role          text not null default 'FAMILY'
                check (role in ('FAMILY','SYSTEM_ADMIN','CONTENT_MODERATOR','SUPPORT_ADMIN','FINANCE_ADMIN')),
  status        text not null default 'ACTIVE' check (status in ('ACTIVE','SUSPENDED')),
  terms_accepted_at timestamptz,
  created_at    timestamptz not null default now()
);
create unique index users_email_uq on users (lower(email));

create table audit_events (
  id bigint generated always as identity primary key,
  actor_id uuid,
  action text not null,
  object_type text not null,
  object_id text,
  detail text,
  created_at timestamptz not null default now()
);

create table templates (
  id uuid primary key default gen_random_uuid(),
  name text not null unique,
  category text not null,
  layout text not null default 'classic' check (layout in ('classic','gallery','minimal')),
  accent text not null default '#5b4b3a' check (accent ~ '^#[0-9a-fA-F]{6}$'),
  font text not null default 'serif' check (font in ('serif','sans')),
  tier int not null default 1 check (tier between 1 and 3),
  active boolean not null default true
);

create table packages (
  id uuid primary key default gen_random_uuid(),
  code text not null unique,
  name text not null,
  price_kes int not null check (price_kes >= 0),
  template_tier int not null,
  max_photos int not null,
  max_videos int not null,
  storage_mb int not null,
  access_days int not null,
  archive_days int not null default 0,
  kind text not null default 'PUBLICATION' check (kind in ('PUBLICATION','ARCHIVE')),
  active boolean not null default true
);

create table memorials (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references users(id),
  template_id uuid not null references templates(id),
  full_name text not null,
  born_on date,
  died_on date,
  accent text check (accent ~ '^#[0-9a-fA-F]{6}$'),
  font text check (font in ('serif','sans')),
  layout text check (layout in ('classic','gallery','minimal')),
  state text not null default 'DRAFT'
        check (state in ('DRAFT','READY','PUBLISHED','SUSPENDED','UNPUBLISHED','EXPIRED')),
  suspended_by_admin boolean not null default false,
  preservation text not null default 'NONE' check (preservation in ('NONE','ARCHIVED')),
  visibility text not null default 'LINK_ONLY' check (visibility in ('PUBLIC','LINK_ONLY','RESTRICTED')),
  access_code_hash text,
  tributes_enabled boolean not null default true,
  tributes_moderated boolean not null default true,
  package_id uuid references packages(id),
  slug text unique,
  published_at timestamptz,
  access_ends_at timestamptz,
  archive_ends_at timestamptz,
  expiry_reminded boolean not null default false,
  archive_reminded boolean not null default false,
  visits bigint not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (born_on is null or died_on is null or died_on >= born_on)
);
create index memorials_owner on memorials(owner_id);

create table sections (
  memorial_id uuid not null references memorials(id) on delete cascade,
  kind text not null check (kind in ('BIOGRAPHY','FAMILY','EDUCATION','CAREER','MILESTONES','FUNERAL','REMEMBRANCE')),
  content text not null,
  primary key (memorial_id, kind)
);

create table collaborators (
  memorial_id uuid not null references memorials(id) on delete cascade,
  email text not null,
  primary key (memorial_id, email)
);

create table media (
  id uuid primary key default gen_random_uuid(),
  memorial_id uuid not null references memorials(id) on delete cascade,
  kind text not null check (kind in ('PHOTO','VIDEO')),
  content_type text not null,
  size_bytes bigint not null,
  sha256 text not null,
  storage_key text not null,
  caption text not null default '',
  album text not null default '',
  position int not null default 0,
  cover boolean not null default false,
  created_at timestamptz not null default now()
);
create index media_memorial on media(memorial_id);
create unique index media_one_cover on media(memorial_id) where cover;

create table payments (
  id uuid primary key default gen_random_uuid(),
  memorial_id uuid not null references memorials(id),
  user_id uuid not null references users(id),
  package_id uuid not null references packages(id),
  amount_kes int not null,
  phone text not null,
  status text not null default 'PENDING' check (status in ('PENDING','SUCCEEDED','FAILED','REVERSED')),
  provider_ref text unique,
  receipt text unique,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
-- at most one open payment per memorial and package (no double STK pushes)
create unique index payments_one_pending on payments(memorial_id, package_id) where status = 'PENDING';

create table tributes (
  id uuid primary key default gen_random_uuid(),
  memorial_id uuid not null references memorials(id) on delete cascade,
  name text not null,
  message text not null,
  status text not null check (status in ('PENDING','APPROVED','REJECTED')),
  reported boolean not null default false,
  created_at timestamptz not null default now()
);
create index tributes_memorial on tributes(memorial_id, status);

create table shares (
  id uuid primary key default gen_random_uuid(),
  memorial_id uuid not null references memorials(id) on delete cascade,
  channel text not null,
  recipient text,
  status text not null,
  created_at timestamptz not null default now()
);

create table notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid references users(id),
  channel text not null check (channel in ('EMAIL','IN_APP')),
  recipient text not null,
  event text not null,
  dedupe_key text unique,
  subject text not null,
  body text not null,
  status text not null default 'QUEUED' check (status in ('QUEUED','SENT','FAILED','READ')),
  attempts int not null default 0,
  created_at timestamptz not null default now()
);
create index notifications_queue on notifications(status) where status = 'QUEUED';
