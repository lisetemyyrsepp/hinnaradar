-- Establish the initial HinnaRadar retailer catalogue.
-- Collection remains disabled until integrations are validated.
-- Preserve existing retailer configuration on code conflicts.

INSERT INTO retailers (
    name,
    code,
    website_url,
    active,
    collection_enabled,
    collection_interval_minutes
)
VALUES
    ('Rimi',   'rimi',   'https://www.rimi.ee',         TRUE, FALSE, 60),
    ('Selver', 'selver', 'https://www.selver.ee',       TRUE, FALSE, 60),
    ('Prisma', 'prisma', 'https://www.prismamarket.ee', TRUE, FALSE, 60),
    ('Maxima', 'maxima', 'https://www.maxima.ee',       TRUE, FALSE, 60),
    ('Coop',   'coop',   'https://www.coop.ee',         TRUE, FALSE, 60),
    ('Lidl',   'lidl',   'https://www.lidl.ee',         TRUE, FALSE, 60)
ON CONFLICT (code) DO NOTHING;
