-- ME Pass Admin : TONONKALO PARTAGÉS entre tous les utilisateurs (comptes et invités)
-- À coller dans Supabase > SQL Editor > New query, puis « Run ». À faire APRÈS supabase_setup.sql et supabase_invite.sql.
-- Ce script peut être relancé sans risque.
--
-- Principe : chaque compte continue d'enregistrer SES tononkalo dans sa propre ligne (app_data, clé « tono_added »).
-- La fonction ci-dessous renvoie les tononkalo de TOUS LES AUTRES comptes (titre, auteur, strophes, rien d'autre).
-- Les données des membres ne passent jamais par cette fonction : elles restent privées.

create or replace function public.shared_tonos(p_token text default null) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare me uuid := auth.uid();
begin
  if me is null then
    me := public._guest_owner(p_token);   -- invité : on exclut les poèmes de son propriétaire (déjà dans sa copie)
    if me is null then return null; end if;
  end if;

  return coalesce((
    select jsonb_agg(q.p order by q.u, q.n)
    from (
      select distinct on (lower(btrim(x.e ->> 'titre')))
             a.user_id as u, x.n,
             jsonb_build_object('titre', x.e ->> 'titre', 'ecr', coalesce(x.e ->> 'ecr', ''), 'strophes', x.e -> 'strophes') as p
      from public.app_data a
      cross join lateral jsonb_array_elements(
        case when jsonb_typeof(a.value) = 'array' then a.value else '[]'::jsonb end
      ) with ordinality as x(e, n)
      where a.key = 'tono_added'
        and a.user_id <> me
        and jsonb_typeof(x.e) = 'object'
        and coalesce(btrim(x.e ->> 'titre'), '') <> ''
        and jsonb_typeof(x.e -> 'strophes') = 'array'
      order by lower(btrim(x.e ->> 'titre')), a.updated_at, a.user_id, x.n
    ) q
  ), '[]'::jsonb);
end $$;

revoke all on function public.shared_tonos(text) from public;
grant execute on function public.shared_tonos(text) to anon, authenticated;
