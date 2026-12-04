# ⏰ Combo Alarme

Alarme para Android pensado para quem trabalha em **escala** (12x36, plantões, turnos que mudam toda semana).

No relógio comum você precisa ficar ligando e desligando alarmes a cada semana. Aqui você **marca no calendário os dias em que trabalha**, e o alarme toca só nesses dias.

## Recursos

- 📅 **Calendário de dias**: toque nos dias de trabalho; o alarme toca só neles
- 🔁 **Preencher 12x36**: marca dia sim, dia não automaticamente (dá para ajustar depois)
- 🗓️ Também repete por dia da semana, como o relógio tradicional
- 🔔 6 sons próprios ou um som do seu celular, volume que aumenta aos poucos
- 📳 5 tipos de vibração
- 😴 Adiar configurável (1 a 30 min; 1, 2, 3, 5 vezes ou sempre)
- 🎨 8 planos de fundo para a tela do alarme
- 👋 Pergunta seu nome e te cumprimenta: **"Combo Bom diaa!!"**, "Combo Boa tardee!!" ou "Combo Boa noitee!!"
- 🔒 Usa o mesmo sistema de alarme do app Relógio do Android (`AlarmManager.setAlarmClock`): toca com o app fechado, a tela bloqueada e no silencioso, e reagenda sozinho depois de reiniciar o celular
- 📴 Funciona offline; só acessa a internet para procurar atualizações nas Releases do GitHub (Configurações › Atualizações)

## Instalar

1. Abra a aba **[Releases](../../releases)** no celular e baixe o `ComboAlarme.apk` mais recente.
2. Toque no arquivo e permita instalar apps desta fonte. Se o Play Protect avisar, toque em "Instalar mesmo assim" (normal para apps fora da Play Store).
3. Abra o app, digite seu nome e libere os itens que aparecem na tela inicial (o aviso some quando está tudo liberado).
4. Na engrenagem, use **Testar alarme agora** e bloqueie a tela: em 10 segundos o alarme aparece.

**Samsung:** em Configurações › Bateria › Limites de uso em segundo plano, confirme que o Combo Alarme **não** está em "Apps em suspensão".

Requer Android 8.0 ou mais novo.

## Como é feito

- Interface: HTML/CSS/JS em `app/src/main/assets/www/index.html`, que também funciona sozinho como PWA no navegador
- Parte nativa (Java, sem bibliotecas externas): `app/src/main/java/com/combo/alarme/`
  - `AlarmStore`: guarda os horários e agenda o próximo alarme
  - `AlarmReceiver` / `BootReceiver`: disparo e reagendamento após reiniciar
  - `AlarmService`: som no canal de alarme, vibração e notificação em tela cheia
  - `AlarmActivity`: a tela do alarme por cima da tela de bloqueio

## Compilar

O APK é gerado automaticamente pelo GitHub Actions a cada envio (`.github/workflows/gerar-apk.yml`).

Para gerar o seu próprio APK assinado num fork, cadastre em *Settings › Secrets and variables › Actions*:

- `KEYSTORE_BASE64`: o arquivo `.keystore` em base64 (alias `combo`)
- `KEYSTORE_PASSWORD`: a senha da chave

Sem esses Secrets o APK é assinado com a chave de debug (instala normalmente, mas não atualiza por cima de outra versão).

Localmente: Android Studio ou `gradle assembleRelease` (JDK 17, Gradle 8.9, Android SDK 34).

## Licença

[MIT](LICENSE)
