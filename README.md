# E-Bank

Application bancaire Spring Boot et Angular. Ce dépôt contient le socle clients, comptes et chatbot. Le parcours de demande de crédit décrit ci-dessous est l’architecture cible du travail complémentaire.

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

## Architecture cible du crédit

```mermaid
flowchart LR
    CLIENT["Client"] --> UI["Angular"]
    ADVISOR["Conseiller"] --> UI
    UI <-->|"Connexion OpenID Connect"| KC["Keycloak"]
    UI -->|"JWT · dépôt confirmé, consultation, décision et tableau de bord"| GW["API Gateway"]
    GW --> CREDIT["Service de crédit · contrôle des rôles et du propriétaire"]
    GW --> NOTIF["Service de notifications · accès aux notifications du client"]
    CREDIT -.->|"Validation des JWT"| KC
    NOTIF -.->|"Validation des JWT"| KC
    CLIENT --> TG["Telegram"]
    TG <-->|"Montant, durée, récapitulatif, confirmation et référence"| BOT["Bot Telegram"]
    BOT -->|"Appel après confirmation explicite"| MCP["Outil MCP de dépôt"]
    MCP -->|"Identité E-Bank vérifiée via l’association Telegram"| CREDIT
    CREDIT --> CDB[("Base crédit · demandes, décisions et associations")]
    CREDIT -->|"Après enregistrement · création et décision · clé = référence"| K["Kafka"]
    K -->|"Événements de décision"| NOTIF
    NOTIF --> NDB[("Base notifications · identifiant d’événement unique")]
```

- Depuis Angular, le client authentifié associe son compte Telegram à son identité E-Bank. L’association doit vérifier le contrôle du compte Telegram avant d’enregistrer le lien avec le sujet Keycloak.
- Les deux canaux utilisent la même validation métier. Le service crée une référence et enregistre la demande au statut « En attente ». Le conseiller accepte ou refuse la demande avec un motif. Une demande traitée conserve sa décision.
- Le tableau de bord utilise une période de dépôt pour calculer les compteurs par statut et le délai moyen entre dépôt et décision pour les demandes traitées.
- Kafka transporte les événements de création et de décision après l’enregistrement en base. Chaque événement possède son propre identifiant. Le service de notifications traite les décisions et déduplique les rejeux via une contrainte d’unicité en base.

La configuration Kafka, les comptes de démonstration Keycloak et les captures du parcours seront renseignés lorsque le parcours sera disponible. L’extension reste à choisir.

### Scénarios de démonstration à vérifier

1. Avec le même compte client, déposer une demande dans Angular et une autre dans Telegram. Vérifier que les deux références sont visibles dans les espaces client et conseiller.
2. Traiter la demande Telegram avec un motif et vérifier la décision, le statut et les indicateurs sur la période choisie.
3. Vérifier qu’un autre client se voit refuser l’accès à la demande et qu’un client ne peut ni décider ni accéder au tableau de bord.
4. Interrompre un dépôt Telegram avant confirmation et vérifier qu’aucune demande n’est enregistrée.
5. Arrêter le service de notifications, traiter une demande, puis redémarrer le service et vérifier la réception. Rejouer le même événement et vérifier que le client voit une seule notification.
