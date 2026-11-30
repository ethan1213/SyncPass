CREATE TABLE notificacion (
 id VARCHAR(36) PRIMARY KEY,
 owner VARCHAR(150) NOT NULL,
 taller_id BIGINT NOT NULL REFERENCES talleres(id) ON DELETE CASCADE,
 tipo VARCHAR(40) NOT NULL,
 horario VARCHAR(50) NOT NULL,
 titulo VARCHAR(200) NOT NULL,
 mensaje VARCHAR(1000) NOT NULL,
 programada_en TIMESTAMP WITH TIME ZONE NOT NULL,
 leida BOOLEAN NOT NULL DEFAULT FALSE,
 UNIQUE(owner,taller_id,tipo,horario)
);
CREATE INDEX notificacion_owner_fecha ON notificacion(owner,programada_en);
