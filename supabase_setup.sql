-- ME Pass Admin : table de synchronisation en ligne
-- À coller dans Supabase > SQL Editor > New query, puis cliquer sur « Run ».

create table if not exists public.app_data (
  user_id    uuid        not null default auth.uid() references auth.users(id) on delete cascade,
  key        text        not null,
  value      jsonb       not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, key)
);

-- Sécurité : chaque compte ne voit et ne modifie que ses propres lignes
alter table public.app_data enable row level security;

drop policy if exists "app_data_select_own" on public.app_data;
drop policy if exists "app_data_insert_own" on public.app_data;
drop policy if exists "app_data_update_own" on public.app_data;
drop policy if exists "app_data_delete_own" on public.app_data;

create policy "app_data_select_own" on public.app_data for select to authenticated using (auth.uid() = user_id);
create policy "app_data_insert_own" on public.app_data for insert to authenticated with check (auth.uid() = user_id);
create policy "app_data_update_own" on public.app_data for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
create policy "app_data_delete_own" on public.app_data for delete to authenticated using (auth.uid() = user_id);

-- Temps réel : les autres téléphones reçoivent les changements immédiatement
do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'app_data'
  ) then
    alter publication supabase_realtime add table public.app_data;
  end if;
end $$;
