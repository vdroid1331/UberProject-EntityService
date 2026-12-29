-- A company gets its invoices in one currency, and pays for rides in this one only.
ALTER TABLE business ADD currency VARCHAR(3) NOT NULL DEFAULT 'INR';
