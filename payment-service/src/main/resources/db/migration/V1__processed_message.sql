-- One row per pain.001 MsgId ever received. The primary key is what makes a
-- second file with the same MsgId a duplicate, even under concurrent requests.
CREATE TABLE processed_message (
    msg_id      VARCHAR(35) PRIMARY KEY, -- ISO 20022 Max35Text
    received_at TIMESTAMPTZ NOT NULL
);
