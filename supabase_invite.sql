-- ME Pass Admin : MODE INVITÉ (code à 6 chiffres)
-- À coller dans Supabase > SQL Editor > New query, puis cliquer sur « Run ».
-- (À faire APRÈS supabase_setup.sql.)  Aucun réglage supplémentaire n'est nécessaire.
-- Ce script peut être relancé sans risque.

-- ---------- 0) nettoyage d'une ancienne version du mode invité (tables/fonctions aux colonnes différentes) ----------
drop policy if exists "app_data_guest_select" on public.app_data;
drop function if exists public.guest_owner();
drop function if exists public.guest_add(text, jsonb);
drop function if exists public.rotate_invite_code();
drop function if exists public.gen_invite_code();
drop table if exists public.invites cascade;
do $$
begin
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'guests')
     and not exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'guests' and column_name = 'token') then
    drop table public.guests cascade;
  end if;
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'invite_attempts')
     and not exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'invite_attempts' and column_name = 'at') then
    drop table public.invite_attempts cascade;
  end if;
end $$;

-- ---------- tables (aucune règle d'accès directe : tout passe par les fonctions plus bas) ----------
create table if not exists public.invite_codes (
  owner      uuid primary key references auth.users(id) on delete cascade,
  code       text not null,
  updated_at timestamptz not null default now()
);
create unique index if not exists invite_codes_code_key on public.invite_codes(code);
alter table public.invite_codes add column if not exists admin boolean not null default false;

create table if not exists public.guests (
  token      text primary key,
  owner      uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
alter table public.guests add column if not exists admin boolean not null default false;

create table if not exists public.invite_attempts (
  id bigserial primary key,
  at timestamptz not null default now()
);

alter table public.invite_codes    enable row level security;
alter table public.guests          enable row level security;
alter table public.invite_attempts enable row level security;

-- ---------- outils internes ----------
create or replace function public._new_code() returns text
language sql volatile set search_path = public as $$
  select lpad((abs(('x' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 8))::bit(32)::bigint) % 1000000)::text, 6, '0')
$$;

create or replace function public._guest_owner(p_token text) returns uuid
language sql stable security definer set search_path = public as $$
  select owner from public.guests where token = p_token
$$;

-- ce que voit un invité : sans l'option admin, seulement la liste (nom, photo, rôle, ID)
create or replace function public._guest_view(p_arr jsonb, p_admin boolean) returns jsonb
language sql immutable set search_path = public as $$
  select case
    when p_admin then p_arr
    when p_arr is null or jsonb_typeof(p_arr) <> 'array' then '[]'::jsonb
    else coalesce((select jsonb_agg(jsonb_strip_nulls(jsonb_build_object(
           'id', x->'id', 'idm', x->'idm', 'nom', x->'nom', 'photo', x->'photo', 'role', x->'role')) order by n)
         from jsonb_array_elements(p_arr) with ordinality t(x, n)), '[]'::jsonb)
  end
$$;

-- ---------- côté PROPRIÉTAIRE (compte connecté) ----------
create or replace function public.my_invite_code() returns text
language plpgsql security definer set search_path = public as $$
declare c text;
begin
  if auth.uid() is null then raise exception 'not_authenticated'; end if;
  select code into c from public.invite_codes where owner = auth.uid();
  if c is null then
    c := public._new_code();
    insert into public.invite_codes(owner, code) values (auth.uid(), c);
  end if;
  return c;
end $$;

create or replace function public.new_invite_code() returns text
language plpgsql security definer set search_path = public as $$
declare c text;
begin
  if auth.uid() is null then raise exception 'not_authenticated'; end if;
  c := public._new_code();
  insert into public.invite_codes(owner, code) values (auth.uid(), c)
    on conflict (owner) do update set code = excluded.code, updated_at = now();
  return c;
end $$;

create or replace function public.revoke_guests() returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'not_authenticated'; end if;
  delete from public.guests where owner = auth.uid();
end $$;

-- option « admin » du code en cours
create or replace function public.invite_is_admin() returns boolean
language sql stable security definer set search_path = public as $$
  select coalesce((select admin from public.invite_codes where owner = auth.uid()), false)
$$;

-- changer l'option crée un NOUVEAU code (un code déjà donné ne change pas de droits en silence)
create or replace function public.set_invite_admin(p_admin boolean) returns text
language plpgsql security definer set search_path = public as $$
declare c text;
begin
  if auth.uid() is null then raise exception 'not_authenticated'; end if;
  c := public._new_code();
  insert into public.invite_codes(owner, code, admin) values (auth.uid(), c, coalesce(p_admin, false))
    on conflict (owner) do update set code = excluded.code, admin = excluded.admin, updated_at = now();
  return c;
end $$;

-- ---------- côté INVITÉ (sans compte) ----------
-- Entrer le code : renvoie un jeton d'invité, et le code change aussitôt (usage unique).
create or replace function public.redeem_invite(p_code text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare o uuid; t text; a boolean;
begin
  delete from public.invite_attempts where at < now() - interval '1 day';
  if (select count(*) from public.invite_attempts where at > now() - interval '10 minutes') >= 8 then
    return jsonb_build_object('error', 'locked');          -- trop d'essais ratés : on bloque 10 minutes
  end if;
  select owner, admin into o, a from public.invite_codes where code = btrim(p_code) limit 1;
  if o is null then
    insert into public.invite_attempts default values;      -- (pas d'exception : l'essai raté doit rester enregistré)
    return jsonb_build_object('error', 'invalid');
  end if;
  t := replace(gen_random_uuid()::text, '-', '') || replace(gen_random_uuid()::text, '-', '');
  insert into public.guests(token, owner, admin) values (t, o, a);
  update public.invite_codes set code = public._new_code(), admin = false, updated_at = now() where owner = o;
  return jsonb_build_object('token', t);
end $$;

-- Lecture des données du propriétaire (liste, profil, tononkalo)
create or replace function public.guest_data(p_token text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare o uuid; a boolean;
begin
  select owner, admin into o, a from public.guests where token = p_token;
  if o is null then return null; end if;                    -- jeton retiré
  return coalesce((select jsonb_object_agg(key, case when key = 'coffre.data.v2' then public._guest_view(value, a) else value end)
                     from public.app_data
                    where user_id = o and key in ('coffre.data.v2','coffre.creator.v1','tono_added','tono_deleted','tono_edited')), '{}'::jsonb)
         || jsonb_build_object('__admin', a);
end $$;

-- AJOUT d'une entrée (l'invité ne peut ni modifier ni supprimer ; rôle toujours « normal »)
create or replace function public.guest_add_entry(p_token text, p_entry jsonb) returns jsonb
language plpgsql security definer set search_path = public as $$
declare o uuid; a boolean; arr jsonb; e jsonb;
begin
  select owner, admin into o, a from public.guests where token = p_token;
  if o is null then return null; end if;
  if jsonb_typeof(p_entry) <> 'object' or coalesce(p_entry->>'id', '') = '' then return null; end if;
  e := jsonb_set(p_entry, '{role}', '"normal"');
  select value into arr from public.app_data where user_id = o and key = 'coffre.data.v2' for update;
  if arr is null or jsonb_typeof(arr) <> 'array' then arr := '[]'::jsonb; end if;
  if exists (select 1 from jsonb_array_elements(arr) x where x->>'id' = e->>'id') then return public._guest_view(arr, a); end if;
  arr := arr || jsonb_build_array(e);
  insert into public.app_data(user_id, key, value, updated_at) values (o, 'coffre.data.v2', arr, now())
    on conflict (user_id, key) do update set value = excluded.value, updated_at = now();
  return public._guest_view(arr, a);
end $$;

-- Tononkalo : l'invité peut AJOUTER et MODIFIER, jamais supprimer
create or replace function public.guest_tono(p_token text, p_op jsonb) returns jsonb
language plpgsql security definer set search_path = public as $$
declare o uuid; k text; cur jsonb; poem jsonb; kind text := p_op->>'op';
begin
  o := public._guest_owner(p_token);
  if o is null then return null; end if;
  if coalesce(btrim(p_op->'poem'->>'titre'), '') = ''
     or coalesce(jsonb_typeof(p_op->'poem'->'strophes'), '') <> 'array' then
    return jsonb_build_object('ok', false);
  end if;
  if jsonb_array_length(p_op->'poem'->'strophes') = 0 then return jsonb_build_object('ok', false); end if;
  poem := jsonb_build_object('titre', p_op->'poem'->>'titre', 'ecr', coalesce(p_op->'poem'->>'ecr', ''), 'strophes', p_op->'poem'->'strophes');

  if kind in ('add', 'edit') then k := 'tono_added';
  elsif kind = 'file' and coalesce(p_op->>'key', '') <> '' then k := 'tono_edited';
  else return jsonb_build_object('ok', false); end if;

  insert into public.app_data(user_id, key, value, updated_at)
    values (o, k, case when k = 'tono_added' then '[]'::jsonb else '{}'::jsonb end, now())
    on conflict (user_id, key) do nothing;
  select value into cur from public.app_data where user_id = o and key = k for update;

  if kind = 'add' then
    if not exists (select 1 from jsonb_array_elements(cur) x where x = poem) then cur := cur || jsonb_build_array(poem); end if;
  elsif kind = 'edit' then
    select coalesce(jsonb_agg(case when lower(btrim(x->>'titre')) = lower(btrim(p_op->>'old')) then poem else x end order by n), '[]'::jsonb)
      into cur from jsonb_array_elements(cur) with ordinality t(x, n);
  else
    cur := cur || jsonb_build_object(p_op->>'key', poem);
  end if;

  update public.app_data set value = cur, updated_at = now() where user_id = o and key = k;
  return jsonb_build_object('ok', true);
end $$;

-- ---------- droits d'exécution ----------
revoke all on function public._new_code()                  from public, anon, authenticated;
revoke all on function public._guest_owner(text)           from public, anon, authenticated;
revoke all on function public._guest_view(jsonb, boolean)  from public, anon, authenticated;
revoke all on function public.invite_is_admin()            from public, anon;
revoke all on function public.set_invite_admin(boolean)    from public, anon;
revoke all on function public.guest_tono(text, jsonb)      from public;
grant execute on function public.invite_is_admin()            to authenticated;
grant execute on function public.set_invite_admin(boolean)    to authenticated;
grant execute on function public.guest_tono(text, jsonb)      to anon, authenticated;
revoke all on function public.my_invite_code()             from public, anon;
revoke all on function public.new_invite_code()            from public, anon;
revoke all on function public.revoke_guests()              from public, anon;
revoke all on function public.redeem_invite(text)          from public;
revoke all on function public.guest_data(text)             from public;
revoke all on function public.guest_add_entry(text, jsonb) from public;

grant execute on function public.my_invite_code()             to authenticated;
grant execute on function public.new_invite_code()            to authenticated;
grant execute on function public.revoke_guests()              to authenticated;
grant execute on function public.redeem_invite(text)          to anon, authenticated;
grant execute on function public.guest_data(text)             to anon, authenticated;
grant execute on function public.guest_add_entry(text, jsonb) to anon, authenticated;
