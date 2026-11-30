-- Rode UMA vez no phpMyAdmin do banco tcc_bd6.
-- Permite mais de uma conta com o mesmo CPF (ex.: a conta do site e a conta do Google
-- da mesma pessoa, com e-mails diferentes). O e-mail continua único.

-- tira a regra "CPF único" (o índice se chama cpf_usuario)
ALTER TABLE `tb_usuario` DROP INDEX `cpf_usuario`;

-- mantém um índice comum, para buscas por CPF continuarem rápidas
ALTER TABLE `tb_usuario` ADD INDEX `idx_cpf_usuario` (`cpf_usuario`);
