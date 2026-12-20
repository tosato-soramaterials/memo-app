-- メモアプリのDB定義（Supabase の SQL Editor で実行済み）
create table if not exists public.notes (
  user_id   uuid   not null references auth.users(id) on delete cascade default auth.uid(),
  id        text   not null,
  data      jsonb  not null,
  updated   bigint not null,
  server_at timestamptz not null default now(),
  primary key (user_id, id)
);
create or replace function public.touch_server_at() returns trigger language plpgsql set search_path = '' as $$
begin new.server_at := clock_timestamp(); return new; end $$;
drop trigger if exists notes_touch on public.notes;
create trigger notes_touch before insert or update on public.notes
for each row execute function public.touch_server_at();
create index if not exists notes_user_server_at on public.notes (user_id, server_at);
alter table public.notes enable row level security;
drop policy if exists "own notes" on public.notes;
create policy "own notes" on public.notes
  for all to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
grant select, insert, update, delete on public.notes to authenticated;
alter publication supabase_realtime add table public.notes;

-- 画像（Supabase Storage）。各ユーザーは自分のフォルダ <user_id>/ だけ読み書きできる
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('images', 'images', false, 5242880, array['image/jpeg'])
on conflict (id) do nothing;

create policy "own images read" on storage.objects for select to authenticated
  using (bucket_id = 'images' and (storage.foldername(name))[1] = (select auth.uid()::text));
create policy "own images insert" on storage.objects for insert to authenticated
  with check (bucket_id = 'images' and (storage.foldername(name))[1] = (select auth.uid()::text));
create policy "own images update" on storage.objects for update to authenticated
  using (bucket_id = 'images' and (storage.foldername(name))[1] = (select auth.uid()::text));
create policy "own images delete" on storage.objects for delete to authenticated
  using (bucket_id = 'images' and (storage.foldername(name))[1] = (select auth.uid()::text));
