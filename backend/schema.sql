-- DocWise Supabase Database Schema & Validation Setup

-- 1. Users Table (Patients, Doctors, Admins)
create table if not exists users (
  id uuid default gen_random_uuid() primary key,
  name text not null check (length(name) >= 2),
  email text unique not null check (email ~* '^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$'),
  password text not null,
  phone text,
  role text default 'patient' check (role in ('patient', 'doctor', 'admin')),
  language text default 'en',
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 2. Specialties Table
create table if not exists specialties (
  id text primary key,
  name text unique not null
);

-- Seed initial specialties
insert into specialties (id, name) values
  ('spec_1', 'General Physician'),
  ('spec_2', 'Cardiologist'),
  ('spec_3', 'Pediatrician'),
  ('spec_4', 'Dermatologist')
on conflict (id) do nothing;

-- 3. Doctors Table
create table if not exists doctors (
  id uuid default gen_random_uuid() primary key,
  user_id uuid references users(id) on delete cascade,
  name text not null,
  email text unique not null,
  pmdc_number text not null,
  qualifications text not null,
  experience_years int default 0 check (experience_years >= 0),
  fee int default 0 check (fee >= 0),
  clinic_address text not null,
  specialty_id text references specialties(id),
  gender text check (gender in ('male', 'female')),
  languages jsonb default '["English", "Urdu"]'::jsonb,
  lat double precision,
  lng double precision,
  rating numeric default 5.0 check (rating between 0 and 5),
  is_verified boolean default false,
  is_sponsored boolean default false,
  photo_path text default '',
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 4. Appointments Table
create table if not exists appointments (
  id uuid default gen_random_uuid() primary key,
  patient_id uuid references users(id) on delete cascade,
  doctor_id uuid references doctors(id) on delete cascade,
  starts_at timestamp with time zone not null,
  mode text default 'IN_PERSON' check (mode in ('IN_PERSON', 'VIDEO')),
  status text default 'CONFIRMED' check (status in ('CONFIRMED', 'COMPLETED', 'CANCELLED')),
  summary text default '',
  family_profile_id text,
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 5. Medical Reports Table
create table if not exists reports (
  id uuid default gen_random_uuid() primary key,
  patient_id uuid references users(id) on delete cascade,
  file_name text not null,
  file_path text not null,
  mime_type text not null,
  summary text default '',
  summary_status text default 'PENDING',
  summary_lang text default 'en',
  shared_with_doctors boolean default false,
  family_profile_id text,
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 6. Family Profiles Table
create table if not exists family_profiles (
  id uuid default gen_random_uuid() primary key,
  patient_id uuid references users(id) on delete cascade,
  name text not null,
  relation text not null,
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 7. Health Profiles Table
create table if not exists health_profiles (
  id uuid default gen_random_uuid() primary key,
  patient_id uuid unique references users(id) on delete cascade,
  blood_group text,
  allergies text,
  chronic_conditions text,
  medications text,
  notes text,
  updated_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 8. Notifications Table
create table if not exists notifications (
  id uuid default gen_random_uuid() primary key,
  user_id uuid references users(id) on delete cascade,
  title text not null,
  body text not null,
  is_read boolean default false,
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- 9. Reviews Table
create table if not exists reviews (
  id uuid default gen_random_uuid() primary key,
  appointment_id uuid references appointments(id) on delete cascade,
  patient_id uuid references users(id) on delete cascade,
  doctor_id uuid references doctors(id) on delete cascade,
  rating int check (rating between 1 and 5),
  problem_addressed text,
  comment text,
  hidden boolean default false,
  created_at timestamp with time zone default timezone('utc'::text, now()) not null
);

-- Disable Row Level Security (RLS) & Grant Full Permissions
alter table users disable row level security;
alter table specialties disable row level security;
alter table doctors disable row level security;
alter table appointments disable row level security;
alter table reports disable row level security;
alter table family_profiles disable row level security;
alter table health_profiles disable row level security;
alter table notifications disable row level security;
alter table reviews disable row level security;

grant all on all tables in schema public to anon, authenticated, service_role;
grant all on all sequences in schema public to anon, authenticated, service_role;
