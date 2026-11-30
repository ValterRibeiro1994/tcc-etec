-- Rode UMA vez no phpMyAdmin do banco tcc_bd6, antes de subir os arquivos PHP.

-- 1) A coluna da foto era BLOB (máximo 64 KB): fotos maiores eram cortadas ou recusadas.
--    MEDIUMBLOB aceita até 16 MB (o site e o app limitam a 5 MB).
ALTER TABLE `tb_denuncia`
  MODIFY `imagem_denuncia` MEDIUMBLOB NULL;

-- 2) Qual usuário do app (Firebase uid) é qual usuário do site (id_usuario).
CREATE TABLE IF NOT EXISTS `tb_sinc_usuario` (
  `firebase_uid` VARCHAR(128) COLLATE utf8mb4_unicode_ci NOT NULL,
  `id_usuario` INT(11) NOT NULL,
  PRIMARY KEY (`firebase_uid`),
  UNIQUE KEY `uk_sinc_usuario` (`id_usuario`),
  CONSTRAINT `fk_sinc_usuario` FOREIGN KEY (`id_usuario`)
    REFERENCES `tb_usuario` (`id_usuario`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3) Qual denúncia do site é qual documento do Firestore, e o que já foi enviado.
--    Sem chave estrangeira de propósito: assim dá para perceber quando a denúncia
--    foi apagada no site e apagar também no app.
CREATE TABLE IF NOT EXISTS `tb_sinc_denuncia` (
  `id_denuncia` INT(11) NOT NULL,
  `firebase_id` VARCHAR(128) COLLATE utf8mb4_unicode_ci NOT NULL,
  `origem` ENUM('app','web') COLLATE utf8mb4_unicode_ci NOT NULL,
  `status_enviado` VARCHAR(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `hash_enviado` CHAR(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `sincronizado_em` DATETIME NOT NULL,
  PRIMARY KEY (`id_denuncia`),
  UNIQUE KEY `uk_sinc_firebase` (`firebase_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
