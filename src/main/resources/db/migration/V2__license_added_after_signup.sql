-- The profile is created at signup. The driver adds the licence and car afterwards.
ALTER TABLE driver MODIFY license_number VARCHAR(255) NULL;
