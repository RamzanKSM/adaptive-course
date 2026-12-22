-- The interface language kept in the profile: ru, fr or ar-SD; null — never chosen (the request's Accept-Language is used).
alter table users add column ui_locale text;
