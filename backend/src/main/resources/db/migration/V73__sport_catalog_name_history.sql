ALTER TABLE matching_sport_events ADD name_snapshot VARCHAR(60) NULL;
-- Earlier events did not capture a name. Do not invent historical values.
