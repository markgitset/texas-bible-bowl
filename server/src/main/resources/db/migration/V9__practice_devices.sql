-- A child's own device, signed in to practice as one person (see JwtService.issuePractice). The token on the device
-- names a row here rather than the person, so it still works after two records of that person are merged, and an adult
-- can sign it out by deleting the row.
CREATE TABLE practice_devices (
    id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,            -- the account that set the device up
    person_id VARCHAR(36) NOT NULL,
    CONSTRAINT practice_devices_pkey PRIMARY KEY (id),
    CONSTRAINT fk_practice_devices_user_id__id FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_practice_devices_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);
CREATE INDEX practice_devices_user_idx ON practice_devices (user_id);
CREATE INDEX practice_devices_person_idx ON practice_devices (person_id);
