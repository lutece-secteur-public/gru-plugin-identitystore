----------------------------------------------------------
-- Filtre par certification du nom de famille (family_name), commun à tous les scripts :
--   attribute_id_family_name : id de l'attribut family_name (3 par défaut)
--   family_name_certifiers   : certifier_code acceptés pour le nom de famille de l'identité
--                              (défaut ARRAY['DEC']) ; 'unknown' = nom non certifié ou absent ;
--                              NULL = pas de filtre (toutes les identités).
--   ex : CALL UPDATE_CITY_CODE_BY_LIBELLE(family_name_certifiers => ARRAY['DEC', 'unknown']);
--
-- Les signatures ayant changé, les anciennes versions des routines de ce fichier sont supprimées
-- d'abord (sinon CREATE OR REPLACE créerait une surcharge et les appels sans argument
-- deviendraient ambigus).
----------------------------------------------------------
DO
$$
DECLARE
    r RECORD;
BEGIN
    FOR r IN SELECT p.oid::REGPROCEDURE AS signature, p.prokind
             FROM pg_proc p
             WHERE p.pronamespace = CURRENT_SCHEMA()::REGNAMESPACE
               AND p.proname IN ('fix_country_names')
        LOOP
            EXECUTE FORMAT('DROP %s %s', CASE r.prokind WHEN 'p' THEN 'PROCEDURE' ELSE 'FUNCTION' END, r.signature);
        END LOOP;
END
$$;

----------------------------------------------------------
-- Code du certificateur d'un attribut d'une identité, 'unknown' si l'attribut
-- est absent ou non certifié.
----------------------------------------------------------
CREATE
    OR REPLACE FUNCTION ATTRIBUTE_CERTIFIER(p_id_identity INTEGER, p_id_attribute INTEGER)
    RETURNS VARCHAR
AS
$$
SELECT COALESCE((SELECT cert.certifier_code
                 FROM identitystore_identity_attribute attr
                          JOIN identitystore_identity_attribute_certificate cert
                               ON cert.id_attribute_certificate = attr.id_certification
                 WHERE attr.id_identity = p_id_identity
                   AND attr.id_attribute = p_id_attribute
                   AND attr.id_certification <> 0), 'unknown')::VARCHAR
$$
    LANGUAGE sql
    STABLE
    PARALLEL SAFE;

 ----------------------------------------------------------
-- Correction des libellés de pays de naissance (birthcountry) saisis en anglais, en langue
-- d'origine ou avec une faute de frappe : chaque libellé connu (comparaison en majuscules)
-- est remplacé par le libellé du référentiel, avec une ligne d'historique par attribut modifié
-- (change_type 1 'updated', ancienne valeur dans change_message).
--
-- Usage :
--   CALL FIX_COUNTRY_NAMES();
--   CALL FIX_COUNTRY_NAMES(family_name_certifiers => NULL);   -- toutes les identités
----------------------------------------------------------
CREATE
    OR REPLACE PROCEDURE FIX_COUNTRY_NAMES(attribute_id_family_name INTEGER DEFAULT 3,
                                           family_name_certifiers VARCHAR[] DEFAULT ARRAY ['DEC'],
                                           attribute_id_birthcountry INTEGER DEFAULT 7,
                                           history_author_name VARCHAR DEFAULT 'script_fix_country_names',
                                           history_client_code VARCHAR DEFAULT 'direct_in_DB',
                                           touch_identity BOOLEAN DEFAULT FALSE)
AS
$$
DECLARE
    v_attribute_key VARCHAR;
    v_nb_updated    BIGINT;
    v_nb_history    BIGINT;
BEGIN
    SELECT key_name
    INTO v_attribute_key
    FROM identitystore_ref_attribute
    WHERE id_attribute = attribute_id_birthcountry;

    IF v_attribute_key IS NULL THEN
        RAISE EXCEPTION 'Attribut % introuvable dans identitystore_ref_attribute', attribute_id_birthcountry;
    END IF;

    WITH mapping (old_label, new_label) AS (
        VALUES
                                  ('ANGLETERRE',               'ROYAUME-UNI'),
                                  ('ARGENTINA',                'ARGENTINE'),
                                  ('AUSTRALIA',                'AUSTRALIE'),
                                  ('AUSTRIA',                  'AUTRICHE'),
                                  ('BELGIUM',                  'BELGIQUE'),
                                  ('BOLIVIA',                  'BOLIVIE'),
                                  ('BRASIL',                   'BRESIL'),
                                  ('BRAZIL',                   'BRESIL'),
                                  ('BULGARIA',                 'BULGARIE'),
                                  ('CHILE',                    'CHILI'),
                                  ('CHINA',                    'CHINE'),
                                  ('COLOMBIA',                 'COLOMBIE'),
                                  ('COREE DU SUD',             'COREE (REPUBLIQUE DE)'),
                                  ('DENMARK',                  'DANEMARK'),
                                  ('ECUADOR',                  'EQUATEUR'),
                                  ('EGYPT',                    'EGYPTE'),
                                  ('ENGLAND',                  'ROYAUME-UNI'),
                                  ('ESPAÑA',                   'ESPAGNE'),
                                  ('ETAS UNIS',                'ETATS-UNIS'),
                                  ('ETATS-UNIS D''AMÉRIQUE',   'ETATS-UNIS'),
                                  ('FANCE',                    'FRANCE'),
                                  ('FEANCE',                   'FRANCE'),
                                  ('FINLAND',                  'FINLANDE'),
                                  ('FR',                       'FRANCE'),
                                  ('FRA',                      'FRANCE'),
                                  ('FRANC',                    'FRANCE'),
                                  ('FRANÇA',                   'FRANCE'),
                                  ('FRANCIA',                  'FRANCE'),
                                  ('GRANDE BRETAGNE',          'ROYAUME-UNI'),
                                  ('GREECE',                   'GRECE'),
                                  ('INDIA',                    'INDE'),
                                  ('INDONESIA',                'INDONESIE'),
                                  ('IRAK',                     'IRAQ'),
                                  ('ITALIA',                   'ITALIE'),
                                  ('ITALY',                    'ITALIE'),
                                  ('JAPAN',                    'JAPON'),
                                  ('LEBANON',                  'LIBAN'),
                                  ('LITHUANIA',                'LITUANIE'),
                                  ('MALAYSIA',                 'MALAISIE'),
                                  ('MEXICO',                   'MEXIQUE'),
                                  ('MÉXICO',                   'MEXIQUE'),
                                  ('MOLDOVA',                  'MOLDAVIE'),
                                  ('NEDERLAND',                'PAYS-BAS'),
                                  ('NETHERLANDS',              'PAYS-BAS'),
                                  ('NEW ZEALAND',              'NOUVELLE-ZELANDE'),
                                  ('NORWAY',                   'NORVEGE'),
                                  ('PERU',                     'PEROU'),
                                  ('PERÚ',                     'PEROU'),
                                  ('PHILIPPINE',               'PHILIPPINES'),
                                  ('POLAND',                   'POLOGNE'),
                                  ('POLSKA',                   'POLOGNE'),
                                  ('REPUBLIC OF KOREA',        'COREE (REPUBLIQUE DE)'),
                                  ('ROMANIA',                  'ROUMANIE'),
                                  ('ROUMAINE',                 'ROUMANIE'),
                                  ('SINGAPORE',                'SINGAPOUR'),
                                  ('SOUTH AFRICA',             'AFRIQUE DU SUD'),
                                  ('SOUTH KOREA',              'COREE (REPUBLIQUE DE)'),
                                  ('SPAIN',                    'ESPAGNE'),
                                  ('SRILANKA',                 'SRI LANKA'),
                                  ('SWEDEN',                   'SUEDE'),
                                  ('SWITZERLAND',              'SUISSE'),
                                  ('SYRIA',                    'SYRIE'),
                                  ('THAILAND',                 'THAILANDE'),
                                  ('TUNIS',                    'TUNISIE'),
                                  ('TUNISIA',                  'TUNISIE'),
                                  ('TURKEY',                   'TURQUIE'),
                                  ('UK',                       'ROYAUME-UNI'),
                                  ('UNITED STATES',            'ETATS-UNIS'),
                                  ('UNITED STATES OF AMERICA', 'ETATS-UNIS'),
                                  ('US',                       'ETATS-UNIS'),
                                  ('USA',                      'ETATS-UNIS')),
         -- Attributs à corriger, avec leur ancienne valeur (pour l'historique)
         targets AS (SELECT attr.id_identity, attr.attribute_value AS old_value, m.new_label
                     FROM identitystore_identity_attribute attr
                              JOIN mapping m ON UPPER(attr.attribute_value) = m.old_label
                     WHERE attr.id_attribute = attribute_id_birthcountry
                       AND (family_name_certifiers IS NULL
                         OR ATTRIBUTE_CERTIFIER(attr.id_identity, attribute_id_family_name) = ANY (family_name_certifiers))),
         updated AS (
             UPDATE identitystore_identity_attribute attr
                 SET attribute_value = t.new_label,
                     lastupdate_date = NOW(),
                     lastupdate_client = history_client_code
                 FROM targets t
                 WHERE attr.id_identity = t.id_identity
                     AND attr.id_attribute = attribute_id_birthcountry
                 RETURNING attr.id_identity, attr.attribute_value, attr.id_certification, t.old_value),
         -- Une ligne d'historique par libellé corrigé
         history AS (
             INSERT INTO identitystore_identity_attribute_history (change_type, change_satus, change_message,
                                                                   author_type, author_name, client_code,
                                                                   id_identity, attribute_key, attribute_value,
                                                                   certification_process, certification_date,
                                                                   modification_date)
                 SELECT 1, 'updated', LEFT('Ancienne valeur : ' || u.old_value, 255), 'application',
                        history_author_name, history_client_code, u.id_identity, v_attribute_key,
                        u.attribute_value, cert.certifier_code, cert.certificate_date, NOW()
                 FROM updated u
                          LEFT JOIN identitystore_identity_attribute_certificate cert
                                    ON cert.id_attribute_certificate = u.id_certification
                 RETURNING id_identity),
         touched AS (
             UPDATE identitystore_identity idt
                 SET last_update_date = NOW()
                 WHERE touch_identity
                     AND idt.id_identity IN (SELECT u.id_identity FROM updated u)
                 RETURNING idt.id_identity)
    SELECT (SELECT COUNT(*) FROM updated), (SELECT COUNT(*) FROM history)
    INTO v_nb_updated, v_nb_history;

    RAISE NOTICE 'Terminé : % libellés de pays corrigés, % lignes d''historique', v_nb_updated, v_nb_history;
END
$$
    LANGUAGE plpgsql;

