-- Stands in for pg_net: a request leaves once the change that made it is saved, and nobody waits for the answer.
create schema if not exists extensions;
create schema net;
create table net.sent (id bigserial primary key, url text, body jsonb, at timestamptz default clock_timestamp());
create function net.http_post(url text, body jsonb default '{}', params jsonb default '{}', headers jsonb default '{}', timeout_milliseconds int default 2000)
returns bigint language plpgsql security definer as $$
declare n bigint;
begin
  insert into net.sent (url, body) values (url, body) returning id into n;
  perform pg_notify('net', json_build_object('url', url, 'body', body)::text);
  return n;
end $$;
