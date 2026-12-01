ALTER TABLE freelancer_profiles ADD COLUMN tier_origin VARCHAR(16) NOT NULL DEFAULT 'AUTOMATIC'
    CHECK (tier_origin IN ('AUTOMATIC','MANUAL'));
UPDATE freelancer_profiles SET tier_origin='MANUAL' WHERE verified=true;
