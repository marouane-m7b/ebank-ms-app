# E-Bank

Application bancaire Spring Boot et Angular. Le projet ajoute au socle bancaire un parcours de demande de crédit depuis Angular et Telegram.

## Lancer toute la pile dans Docker Desktop

Avec JDK 21 et Maven disponibles sur Windows, préparer les JAR depuis la racine du dépôt. Dans Git Bash, exécuter les commandes suivantes.

```bash
for service in discovery-service customer-service ebank-service gateway-service ebank-bot credit-service notification-service; do
  mvn -f "$service/pom.xml" -DskipTests package || exit 1
done
docker compose up -d --build
docker compose ps
```

Définir `TELEGRAM_TOKEN` dans le terminal avant la commande Compose pour activer la réception des messages. Angular est accessible sur le port 4200 et Eureka sur le port 8761. La pile Docker lance le bot dans le profil `telegram-credit`. Elle utilise les ports locaux listés ci-dessous.

## Lancer le socle en local

Prérequis : JDK 21, Maven, Node.js (24 recommandé) et npm. Depuis la racine du dépôt, lancer chaque service dans son propre terminal, dans cet ordre, en attendant que Eureka soit disponible avant de démarrer les autres services.

| Service | Port | Commande |
| --- | --- | --- |
| Eureka | 8761 | `mvn -f discovery-service/pom.xml spring-boot:run` |
| Clients | 8056 | `mvn -f customer-service/pom.xml spring-boot:run` |
| Comptes | 8057 | `mvn -f ebank-service/pom.xml spring-boot:run` |
| Passerelle | 9999 | `mvn -f gateway-service/pom.xml spring-boot:run` |
| Chatbot | 8058 | `mvn -f ebank-bot/pom.xml spring-boot:run` |

Pour le chatbot, définir `GROQ_API_KEY`, `TELEGRAM_TOKEN` et `DISCORD_TOKEN` dans son terminal avant le lancement. Le bot peut être laissé arrêté pour vérifier uniquement les comptes. Les bases H2 des clients et des comptes sont en mémoire.

```bash
cd angular-front
npm ci
npm start
```

Ouvrir [Angular](http://localhost:4200/) et vérifier l’enregistrement des services dans [Eureka](http://localhost:8761/). La liste des comptes est également accessible via la [passerelle](http://localhost:9999/EBANK-SERVICE/accounts).

## Architecture du socle

```mermaid
flowchart LR
    UI["Angular · 4200"] --> GW["Gateway · 9999"]
    GW --> CU["customer-service · 8056"]
    GW --> AC["ebank-service · 8057"]
    GW --> BOT["ebank-bot · 8058"]
    AC -->|"OpenFeign"| CU
    GW -.->|"Découverte"| EU["Eureka · 8761"]
    CU -.-> EU
    AC -.-> EU
    BOT -.-> EU
    TG["Telegram"] --> BOT
    DC["Discord"] --> BOT
    BOT --> GROQ["Groq"]
```

## Lancer le parcours de crédit

Démarrer Docker Desktop, puis lancer depuis la racine du dépôt. Utiliser un terminal par microservice.

```bash
docker compose up -d kafka keycloak
mvn -f credit-service/pom.xml spring-boot:run
mvn -f notification-service/pom.xml spring-boot:run
```

Lancer la passerelle et Angular comme indiqué plus haut, puis ouvrir [Crédits](http://localhost:4200/credits). Keycloak importe le realm `ebank` sur le port 8080. Les comptes fictifs suivants utilisent leur nom comme mot de passe.

| Utilisateur | Rôle |
| --- | --- |
| `client-demo` | Client |
| `client-autre` | Autre client |
| `conseiller-demo` | Conseiller |

Kafka écoute sur le port 9092 depuis Windows. Les conteneurs Spring utilisent kafka:29092. Le topic `ebank.credit.events` reçoit les événements de crédit. La boîte d’envoi transactionnelle publie après la validation en base et retente les publications en cas de panne. Le consommateur utilise le groupe `ebank-notifications`. Les paramètres `KAFKA_BOOTSTRAP_SERVERS` et `CREDIT_EVENTS_TOPIC` permettent de changer le broker et le topic. Les deux nouveaux services possèdent chacun une base H2 sur disque.

Pour lancer uniquement les commandes Telegram de crédit, définir `TELEGRAM_TOKEN` dans le terminal du bot et démarrer le profil `telegram-credit`.

```bash
mvn -f ebank-bot/pom.xml spring-boot:run -Dspring-boot.run.profiles=telegram-credit
```

Se connecter dans Angular et utiliser **Associer Telegram**. Envoyer ensuite au bot en privé les commandes suivantes.

| Commande | Effet |
| --- | --- |
| `/lier CODE` | Associe le compte Telegram avec le code Angular valable cinq minutes |
| `/credit 1200 12` | Affiche le récapitulatif pour 1200 sur 12 mois |
| `/confirmer` | Dépose la demande et renvoie sa référence |
| `/annuler` | Supprime le brouillon |
| `/statut RÉFÉRENCE` | Consulte le statut via MCP, l’extension retenue |

Le bot utilise le client confidentiel Keycloak `ebank-telegram` pour appeler MCP. Le secret fourni dans le realm est destiné à la démonstration locale. Après rotation dans Keycloak, définir `CREDIT_TELEGRAM_SECRET` dans le terminal du bot.

## Architecture du crédit

```mermaid
flowchart LR
    CLIENT["Client"] --> UI["Angular"]
    ADVISOR["Conseiller"] --> UI
    UI <-->|"Connexion OpenID Connect"| KC["Keycloak"]
    UI -->|"JWT · dépôt, association Telegram, consultation et décision"| GW["API Gateway"]
    GW --> CREDIT["Service de crédit · contrôle des rôles et du propriétaire"]
    GW --> NOTIF["Service de notifications · accès aux notifications du client"]
    CREDIT -.->|"Validation des JWT"| KC
    NOTIF -.->|"Validation des JWT"| KC
    CLIENT --> TG["Telegram"]
    TG <-->|"Montant, durée, récapitulatif, confirmation et référence"| BOT["Bot Telegram"]
    BOT -->|"Appel après confirmation explicite"| MCP["Outil MCP de dépôt"]
    MCP -->|"Jeton du bot et identité E-Bank vérifiée via l’association Telegram"| CREDIT
    CREDIT --> CDB[("Base crédit · demandes, décisions et associations")]
    CREDIT -->|"Après enregistrement · création et décision · clé = référence"| K["Kafka"]
    K -->|"Événements de décision"| NOTIF
    NOTIF --> NDB[("Base notifications · identifiant d’événement unique")]
```

- Depuis Angular, le client authentifié associe son compte Telegram à son identité E-Bank. L’association doit vérifier le contrôle du compte Telegram avant d’enregistrer le lien avec le sujet Keycloak.
- Les deux canaux utilisent la même validation métier. Le service crée une référence et enregistre la demande au statut « En attente ». Le conseiller accepte ou refuse la demande avec un motif. Une demande traitée conserve sa décision.
- Le tableau de bord utilise une période de dépôt pour calculer les compteurs par statut et le délai moyen entre dépôt et décision pour les demandes traitées.
- Kafka transporte les événements de création et de décision après l’enregistrement en base. Chaque événement possède son propre identifiant. Le service de notifications traite les décisions et déduplique les rejeux via une contrainte d’unicité en base.

### Scénarios de démonstration à vérifier

1. Avec le même compte client, déposer une demande dans Angular et une autre dans Telegram. Vérifier que les deux références sont visibles dans les espaces client et conseiller.
2. Traiter la demande Telegram avec un motif et vérifier la décision, le statut et les indicateurs sur la période choisie.
3. Vérifier qu’un autre client se voit refuser l’accès à la demande et qu’un client ne peut ni décider ni accéder au tableau de bord.
4. Interrompre un dépôt Telegram avant confirmation et vérifier qu’aucune demande n’est enregistrée.
5. Arrêter le service de notifications, traiter une demande, puis redémarrer le service et vérifier la réception. Rejouer le même événement et vérifier que le client voit une seule notification.

## Captures de la démonstration

Le [rapport PDF](rapport/rapport.pdf) détaille la démonstration complète.

### Pile Docker

![Pile Docker](rapport/captures/01-docker-stack.png)

### Confirmation du dépôt Angular

![Confirmation du dépôt Angular](rapport/captures/06-angular-credit-reference.png)

### Confirmation du dépôt Telegram

![Confirmation du dépôt Telegram](rapport/captures/12-telegram-credit-reference.png)

### Historique client avec les deux canaux

![Historique client avec les deux canaux](rapport/captures/13-client-both-channels.png)

### Décision et indicateurs actualisés

![Décision et indicateurs actualisés](rapport/captures/19-advisor-decision-saved.png)

### Notification après redémarrage

![Notification après redémarrage](rapport/captures/23-client-notification-after-restart.png)

### Notification unique après rejeu

![Notification unique après rejeu](rapport/captures/25-client-notification-after-replay.png)

### Accès refusé à un autre client

![Accès refusé à un autre client](rapport/captures/26-other-client-request-denied.png)

### Droits conseiller vérifiés

![Droits conseiller vérifiés](rapport/captures/27-client-advisor-access-denied.png)

### Suivi du statut via Telegram

![Suivi du statut via Telegram](rapport/captures/30-telegram-status-extension.png)

## Vérifications

```bash
mvn -f credit-service/pom.xml test
mvn -f notification-service/pom.xml test
mvn -f ebank-bot/pom.xml -Dtest=TelegramCreditFlowTest test
cd angular-front
npm run build
```

Le test local a vérifié la connexion Keycloak, les deux canaux au niveau des API, le refus des accès hors rôle ou hors propriétaire, le rattrapage des notifications après redémarrage et l’absence de doublon après rejeu Kafka. La réception des messages par Telegram nécessite un jeton BotFather.

Pour rejouer un événement de décision pendant la démonstration, relever la ligne JSON de la référence voulue et conserver sa clé et son identifiant d’événement. Les commandes suivantes sont prévues pour Git Bash.

```bash
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic ebank.credit.events \
  --from-beginning --timeout-ms 5000 --property print.key=true --property 'key.separator=|'

# Coller une seule ligne REFERENCE|JSON issue du consommateur.
read -r event
printf '%s\n' "$event" | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic ebank.credit.events \
  --property parse.key=true --property 'key.separator=|'
```

## Vidéo de démonstration

[Voir la vidéo de démonstration](demonstration/ebank-demonstration.mp4).
