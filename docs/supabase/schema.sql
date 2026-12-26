begin;

create schema if not exists stryde_private;
revoke all on schema stryde_private from public, anon, authenticated;
grant usage on schema stryde_private to authenticated;

create table public.profiles (
    user_id uuid primary key references auth.users(id) on delete cascade,
    handle text not null unique check (handle ~ '^[a-z0-9_]{3,24}$'),
    display_name text not null check (char_length(trim(display_name)) between 1 and 40),
    avatar text not null default '⚡' check (char_length(avatar) between 1 and 16)
);

create table public.friendships (
    person_a uuid not null references public.profiles(user_id) on delete cascade,
    person_b uuid not null references public.profiles(user_id) on delete cascade,
    requested_by uuid not null references public.profiles(user_id) on delete cascade,
    accepted boolean not null default false,
    primary key (person_a, person_b),
    check (person_a < person_b and requested_by in (person_a, person_b))
);
create index friendships_person_b on public.friendships(person_b, person_a);

create table public.cloud_records (
    user_id uuid not null references auth.users(id) on delete cascade,
    kind text not null,
    key text not null check (char_length(key) between 3 and 150),
    updated_at bigint not null check (updated_at >= 0),
    revision uuid not null,
    deleted boolean not null,
    value jsonb not null,
    primary key (user_id, kind, key),
    check (split_part(key, '/', 1) = kind),
    check (
        (deleted and value = 'null'::jsonb) or
        (not deleted and value <> 'null'::jsonb)
    ),
    check (
        deleted or kind <> 'session' or
        (
            jsonb_typeof(value -> 'shared') = 'boolean' and
            jsonb_typeof(value -> 'active') = 'boolean' and
            (value #>> '{session,epochDay}')::bigint between -100000000 and 100000000 and
            (value #>> '{session,durationSec}')::bigint between 1 and 2147483647 and
            coalesce((value #>> '{session,distanceM}')::double precision, 0) between 0 and 1e12
        ) is true
    )
) partition by list (kind);
create table public.sessions partition of public.cloud_records for values in ('session');
create table public.cloud_items partition of public.cloud_records for values in ('type', 'goal', 'plan', 'setting');
create index stryde_records_cursor on public.cloud_records(user_id, key collate "C");
create index sessions_shared_day on public.sessions(user_id, ((value #>> '{session,epochDay}')::bigint))
    where not deleted and value -> 'shared' = 'true'::jsonb and value -> 'active' = 'true'::jsonb;

create table public.photos_metadata (
    user_id uuid not null,
    id uuid not null,
    session_kind text not null default 'session' check (session_kind = 'session'),
    session_key text not null,
    sort_order integer not null default 0,
    primary key (user_id, id),
    foreign key (user_id, session_kind, session_key)
        references public.cloud_records(user_id, kind, key) on delete cascade
);
create index photos_metadata_session on public.photos_metadata(user_id, session_kind, session_key);

create table public.friend_challenges (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references public.profiles(user_id) on delete cascade,
    title text not null check (char_length(trim(title)) between 1 and 60),
    target_minutes integer not null check (target_minutes between 1 and 10080),
    start_day bigint not null,
    end_day bigint not null check (end_day = start_day + 6)
);
create index friend_challenges_owner on public.friend_challenges(owner_id);
create table public.challenge_membership (
    challenge_id uuid not null references public.friend_challenges(id) on delete cascade,
    user_id uuid not null references public.profiles(user_id) on delete cascade,
    accepted boolean not null default false,
    primary key (challenge_id, user_id)
);
create index challenge_membership_user on public.challenge_membership(user_id, challenge_id);

alter table public.profiles enable row level security;
alter table public.friendships enable row level security;
alter table public.cloud_records enable row level security;
alter table public.sessions enable row level security;
alter table public.cloud_items enable row level security;
alter table public.photos_metadata enable row level security;
alter table public.friend_challenges enable row level security;
alter table public.challenge_membership enable row level security;

revoke all on public.profiles, public.friendships, public.cloud_records, public.sessions,
    public.cloud_items, public.photos_metadata, public.friend_challenges, public.challenge_membership
    from public, anon, authenticated;

grant select on public.profiles, public.friendships, public.cloud_records, public.sessions,
    public.cloud_items, public.photos_metadata, public.friend_challenges, public.challenge_membership to authenticated;
grant insert, update on public.profiles, public.cloud_records to authenticated;

create policy profiles_own on public.profiles for all to authenticated using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
create policy friendships_own on public.friendships for select to authenticated using ((select auth.uid()) in (person_a, person_b));
create policy records_own on public.cloud_records for all to authenticated using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
create policy sessions_own on public.sessions for select to authenticated using (user_id = (select auth.uid()));
create policy cloud_items_own on public.cloud_items for select to authenticated using (user_id = (select auth.uid()));
create policy photos_own on public.photos_metadata for select to authenticated using (user_id = (select auth.uid()));
create policy challenges_own on public.friend_challenges for select to authenticated using (owner_id = (select auth.uid()));
create policy membership_own on public.challenge_membership for select to authenticated using (user_id = (select auth.uid()));

create function stryde_private.encode_record(r public.cloud_records)
returns jsonb language sql immutable set search_path = '' as $$
    select jsonb_build_object('key', r.key, 'updatedAt', r.updated_at,
        'revision', r.revision, 'deleted', r.deleted, 'value', r.value);
$$;

create function public.read_stryde_records(p_after text)
returns jsonb language sql stable security invoker set search_path = '' as $$
    select coalesce(jsonb_agg(stryde_private.encode_record(r) order by r.key collate "C"), '[]'::jsonb)
    from (
        select * from public.cloud_records
        where user_id = (select auth.uid()) and key collate "C" > p_after collate "C"
        order by key collate "C" limit 100
    ) r;
$$;

create function public.write_stryde_records(p_records jsonb)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
    me uuid := auth.uid();
begin
    if me is null or jsonb_array_length(p_records) > 40 then
        raise exception 'Invalid sync batch' using errcode = '22023';
    end if;
    insert into public.cloud_records as current (user_id, kind, key, updated_at, revision, deleted, value)
    select me, split_part(record.key, '/', 1), record.key, record."updatedAt", record.revision,
        record.deleted, coalesce(record.value, 'null'::jsonb)
    from jsonb_to_recordset(p_records) record(key text, "updatedAt" bigint, revision uuid, deleted boolean, value jsonb)
    order by record.key collate "C"
    on conflict (user_id, kind, key) do update set
        updated_at = excluded.updated_at, revision = excluded.revision, deleted = excluded.deleted, value = excluded.value
    where (excluded.updated_at, excluded.deleted, excluded.revision) > (current.updated_at, current.deleted, current.revision);

    return (
        select coalesce(jsonb_agg(stryde_private.encode_record(r)), '[]'::jsonb)
        from public.cloud_records r
        where r.user_id = me and r.kind = split_part(r.key, '/', 1)
            and r.key in (select entry ->> 'key' from jsonb_array_elements(p_records) entry)
    );
end;
$$;

create function public.save_stryde_profile(p_handle text, p_name text, p_avatar text)
returns void language sql security invoker set search_path = '' as $$
    insert into public.profiles(user_id, handle, display_name, avatar)
    values (auth.uid(), p_handle, trim(p_name), p_avatar)
    on conflict (user_id) do update set handle = excluded.handle, display_name = excluded.display_name, avatar = excluded.avatar;
$$;

create function stryde_private.friends(a uuid, b uuid)
returns boolean language sql stable set search_path = '' as $$
    select exists (select 1 from public.friendships
        where person_a = least(a, b) and person_b = greatest(a, b) and accepted);
$$;

create function stryde_private.request_friend(p_handle text)
returns void language plpgsql security definer set search_path = '' as $$
declare
    me uuid := auth.uid();
    other uuid;
begin
    if me is null or not exists (select 1 from public.profiles where user_id = me) then
        raise exception 'Create a profile first' using errcode = '42501';
    end if;
    select user_id into other from public.profiles where handle = p_handle;
    if other is null then raise exception 'Handle not found' using errcode = 'P0002'; end if;
    if other = me then raise exception 'Choose another handle' using errcode = '22023'; end if;
    insert into public.friendships(person_a, person_b, requested_by)
    values (least(me, other), greatest(me, other), me)
    on conflict (person_a, person_b) do nothing;
end;
$$;

create function stryde_private.answer_friend(p_other uuid, p_accept boolean)
returns void language plpgsql security definer set search_path = '' as $$
declare me uuid := auth.uid();
begin
    if me is null then raise exception 'Sign in first' using errcode = '42501'; end if;
    if p_accept then
        update public.friendships set accepted = true
        where person_a = least(me, p_other) and person_b = greatest(me, p_other)
            and requested_by = p_other and not accepted;
    else
        -- Decline an invite, withdraw your request, or remove an accepted friend.
        delete from public.friendships where person_a = least(me, p_other) and person_b = greatest(me, p_other);
    end if;
end;
$$;

create function stryde_private.shared_days(p_user uuid, p_start bigint, p_end bigint)
returns table(day bigint, seconds bigint, meters double precision)
language sql stable set search_path = '' as $$
    select (s.value #>> '{session,epochDay}')::bigint,
        sum((s.value #>> '{session,durationSec}')::integer),
        sum(coalesce((s.value #>> '{session,distanceM}')::double precision, 0))
    from public.sessions s
    where s.user_id = p_user and not s.deleted
        and s.value -> 'shared' = 'true'::jsonb and s.value -> 'active' = 'true'::jsonb
        and (s.value #>> '{session,epochDay}')::bigint between p_start and p_end
    group by 1;
$$;

create function stryde_private.social_snapshot(p_today bigint)
returns jsonb language sql stable security definer set search_path = '' as $$
    with recursive
    viewer as (
        select auth.uid() as id, p_today as today,
            p_today - mod(mod(p_today + 3, 7) + 7, 7) as monday
        where auth.uid() is not null
            and abs(p_today - (timezone('UTC', now())::date - date '1970-01-01')) <= 1
    ),
    peers as (
        select v.*, v.id as peer, 'self' as relation from viewer v
        union all
        select v.*, case f.person_a when v.id then f.person_b else f.person_a end,
            case when f.accepted then 'friend' when f.requested_by = v.id then 'outgoing' else 'incoming' end
        from viewer v join public.friendships f on v.id in (f.person_a, f.person_b)
    ),
    boards as (
        select p.peer, p.relation, p.today, p.monday, profile.handle, profile.display_name, profile.avatar,
            greatest(1, least(240, coalesce((case when settings.value #>> '{}' ~ '^[0-9]{1,3}$'
                then settings.value #>> '{}' end)::integer, 20))) * 60 as threshold
        from peers p join public.profiles profile on profile.user_id = p.peer
        left join public.cloud_items settings on settings.user_id = p.peer and settings.kind = 'setting'
            and settings.key = 'setting/activeDayMinutes' and not settings.deleted
    ),
    days as (
        select b.peer, d.day, d.seconds, d.meters
        from boards b cross join lateral stryde_private.shared_days(
            b.peer, -100000000, b.today
        ) d where b.relation in ('self', 'friend')
    ),
    streak(peer, day) as (
        select b.peer, case when exists (select 1 from days d where d.peer = b.peer
            and d.day = b.today and d.seconds >= b.threshold) then b.today else b.today - 1 end
        from boards b where b.relation in ('self', 'friend')
        union all
        select s.peer, s.day - 1 from streak s join boards b on b.peer = s.peer
        join days d on d.peer = s.peer and d.day = s.day and d.seconds >= b.threshold
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'userId', b.peer, 'handle', b.handle, 'name', b.display_name, 'avatar', b.avatar, 'relation', b.relation,
        'streak', greatest(0, (select count(*) from streak s where s.peer = b.peer) - 1),
        'minutes', coalesce((select floor(sum(d.seconds) / 60) from days d where d.peer = b.peer and d.day >= b.monday), 0)::bigint,
        'days', (select count(*) from days d where d.peer = b.peer and d.day >= b.monday and d.seconds >= b.threshold),
        'km', coalesce((select sum(d.meters) / 1000 from days d where d.peer = b.peer and d.day >= b.monday), 0)
    ) order by b.handle), '[]'::jsonb) from boards b;
$$;

create function stryde_private.create_challenge(p_title text, p_target integer)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
    me uuid := auth.uid();
    today bigint := timezone('UTC', now())::date - date '1970-01-01';
    created uuid;
begin
    if me is null or not exists (select 1 from public.profiles where user_id = me) then
        raise exception 'Create a profile first' using errcode = '42501';
    end if;
    insert into public.friend_challenges(owner_id, title, target_minutes, start_day, end_day)
    values (me, trim(p_title), p_target, today, today + 6) returning id into created;
    insert into public.challenge_membership(challenge_id, user_id, accepted) values (created, me, true);
    return created;
end;
$$;

create function stryde_private.invite_challenge(p_challenge uuid, p_friend uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare me uuid := auth.uid();
begin
    if me is null or not stryde_private.friends(me, p_friend) or not exists (
        select 1 from public.friend_challenges where id = p_challenge and owner_id = me
            and end_day >= timezone('UTC', now())::date - date '1970-01-01'
    ) then
        raise exception 'Invite an accepted friend to your active challenge' using errcode = '42501';
    end if;
    insert into public.challenge_membership(challenge_id, user_id) values (p_challenge, p_friend) on conflict do nothing;
end;
$$;

create function stryde_private.answer_challenge(p_challenge uuid, p_accept boolean)
returns void language plpgsql security definer set search_path = '' as $$
declare me uuid := auth.uid();
begin
    if me is null then raise exception 'Sign in first' using errcode = '42501'; end if;
    if p_accept then
        update public.challenge_membership m set accepted = true
        from public.friend_challenges c where m.challenge_id = p_challenge and m.user_id = me
            and c.id = m.challenge_id and stryde_private.friends(me, c.owner_id)
            and c.end_day >= timezone('UTC', now())::date - date '1970-01-01';
    else
        delete from public.challenge_membership where challenge_id = p_challenge and user_id = me;
    end if;
end;
$$;

create function stryde_private.challenge_snapshot()
returns jsonb language sql stable security definer set search_path = '' as $$
    with viewer as (select auth.uid() as id where auth.uid() is not null)
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', c.id, 'ownerId', c.owner_id, 'title', c.title, 'target', c.target_minutes,
        'startDay', c.start_day, 'endDay', c.end_day, 'accepted', mine.accepted,
        'progress', coalesce((
            select jsonb_agg(jsonb_build_object('userId', m.user_id, 'name', p.display_name,
                'minutes', coalesce((
                    select sum(d.seconds)::bigint / 60
                    from stryde_private.shared_days(
                        m.user_id, c.start_day, least(c.end_day, timezone('UTC', now())::date - date '1970-01-01')
                    ) d
                ), 0)) order by p.handle)
            from public.challenge_membership m join public.profiles p on p.user_id = m.user_id
            where m.challenge_id = c.id and mine.accepted and m.accepted
                and (m.user_id = v.id or stryde_private.friends(v.id, m.user_id))
        ), '[]'::jsonb)
    ) order by c.start_day desc, c.id), '[]'::jsonb)
    from viewer v join public.challenge_membership mine on mine.user_id = v.id
    join public.friend_challenges c on c.id = mine.challenge_id
    where c.owner_id = v.id or stryde_private.friends(v.id, c.owner_id);
$$;

create function stryde_private.delete_account()
returns void language plpgsql security definer set search_path = '' as $$
declare me uuid := auth.uid();
begin
    if me is null or not exists (
        select 1 from auth.sessions where user_id = me and id = (auth.jwt() ->> 'session_id')::uuid
    ) then
        raise exception 'Active session required' using errcode = '42501';
    end if;
    delete from auth.users where id = me;
end;
$$;

-- PostgREST wrappers stay invoker-only. Privileged functions live outside the exposed schema.
create function public.request_stryde_friend(p_handle text) returns void language sql set search_path = '' as $$ select stryde_private.request_friend(p_handle) $$;
create function public.answer_stryde_friend(p_other uuid, p_accept boolean) returns void language sql set search_path = '' as $$ select stryde_private.answer_friend(p_other, p_accept) $$;
create function public.stryde_social_snapshot(p_today bigint) returns jsonb language sql stable set search_path = '' as $$ select stryde_private.social_snapshot(p_today) $$;
create function public.create_stryde_challenge(p_title text, p_target integer) returns uuid language sql set search_path = '' as $$ select stryde_private.create_challenge(p_title, p_target) $$;
create function public.invite_stryde_challenge(p_challenge uuid, p_friend uuid) returns void language sql set search_path = '' as $$ select stryde_private.invite_challenge(p_challenge, p_friend) $$;
create function public.answer_stryde_challenge(p_challenge uuid, p_accept boolean) returns void language sql set search_path = '' as $$ select stryde_private.answer_challenge(p_challenge, p_accept) $$;
create function public.stryde_challenge_snapshot() returns jsonb language sql stable set search_path = '' as $$ select stryde_private.challenge_snapshot() $$;
create function public.delete_stryde_account() returns void language sql set search_path = '' as $$ select stryde_private.delete_account() $$;

revoke all on all functions in schema stryde_private from public, anon, authenticated;
grant execute on function stryde_private.encode_record(public.cloud_records), stryde_private.request_friend(text),
    stryde_private.answer_friend(uuid, boolean), stryde_private.social_snapshot(bigint),
    stryde_private.create_challenge(text, integer), stryde_private.invite_challenge(uuid, uuid),
    stryde_private.answer_challenge(uuid, boolean), stryde_private.challenge_snapshot(), stryde_private.delete_account()
    to authenticated;

revoke all on function public.read_stryde_records(text), public.write_stryde_records(jsonb),
    public.save_stryde_profile(text, text, text), public.request_stryde_friend(text), public.answer_stryde_friend(uuid, boolean),
    public.stryde_social_snapshot(bigint), public.create_stryde_challenge(text, integer), public.invite_stryde_challenge(uuid, uuid),
    public.answer_stryde_challenge(uuid, boolean), public.stryde_challenge_snapshot(), public.delete_stryde_account()
    from public, anon, authenticated;
grant execute on function public.read_stryde_records(text), public.write_stryde_records(jsonb),
    public.save_stryde_profile(text, text, text), public.request_stryde_friend(text), public.answer_stryde_friend(uuid, boolean),
    public.stryde_social_snapshot(bigint), public.create_stryde_challenge(text, integer), public.invite_stryde_challenge(uuid, uuid),
    public.answer_stryde_challenge(uuid, boolean), public.stryde_challenge_snapshot(), public.delete_stryde_account()
    to authenticated;

notify pgrst, 'reload schema';
commit;
