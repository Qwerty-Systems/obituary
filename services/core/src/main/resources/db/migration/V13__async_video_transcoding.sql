alter table media add column rendition_storage_key text;
alter table media add column rendition_size_bytes bigint;
alter table media add column transcode_status text not null default 'NOT_REQUIRED';
alter table media add column transcode_started_at timestamptz;

alter table media add constraint media_transcode_status_check
  check (transcode_status in ('NOT_REQUIRED','PENDING','PROCESSING','COMPLETED','FAILED'));
alter table media add constraint media_rendition_fields_check
  check (
    (transcode_status = 'COMPLETED' and rendition_storage_key is not null and rendition_size_bytes > 0)
    or (transcode_status <> 'COMPLETED' and rendition_storage_key is null and rendition_size_bytes is null)
  );

update media set transcode_status = 'PENDING' where kind = 'VIDEO';

create index media_transcode_queue on media(created_at, id) where transcode_status = 'PENDING';
