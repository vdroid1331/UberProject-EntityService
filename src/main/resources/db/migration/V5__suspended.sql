-- The auth service decides this. The copy here is for profiles, lists and matching.
ALTER TABLE rider ADD suspended BIT(1) NOT NULL DEFAULT 0;
ALTER TABLE driver ADD suspended BIT(1) NOT NULL DEFAULT 0;
