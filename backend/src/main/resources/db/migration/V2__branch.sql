-- Branches of the bank, owned by the branch module. Minimal for now: code and name only.
create table branch (
    code varchar(10) primary key,
    name text        not null
);

insert into branch (code, name) values ('001', 'Kantor Pusat');
