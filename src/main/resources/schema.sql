create table if not exists orders(id bigint auto_increment primary key, customer_id bigint not null,
 restaurant_id bigint not null, idem_key varchar(100) not null, total decimal(10,2) not null,
 status varchar(20) not null default 'PLACED', paid boolean not null default false, rider_id bigint,
 lat double not null, lng double not null, created_at timestamp default current_timestamp, unique(customer_id, idem_key));
create table if not exists riders(id bigint primary key, capacity int not null default 2,
 load_count int not null default 0, last_seen timestamp(3) not null);
create table if not exists offers(id bigint auto_increment primary key, order_id bigint not null,
 rider_id bigint not null, status varchar(20) not null default 'PENDING', expires_at timestamp(3) not null,
 index(rider_id), index(order_id));
create table if not exists payment_events(id varchar(100) primary key);
create table if not exists users(id bigint auto_increment primary key, role varchar(20) not null, lat double, lng double, email varchar(150) unique, password_hash varchar(200));
