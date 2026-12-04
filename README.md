# banking-cli-project
CLI Banking app created for Revature full-stack training

Created by Matt Miller (https://github.com/Rellzn) and Siji Doherty (https://github.com/siji-d)

THe application has customer and employee roles, built for Revature Full-stack Java training

The Application supports
Customers - Register, Log in, Open Checking/Saving Accounts, deposit, withdraw, transfer, view + filter transaction history, close accounts, see why your account has been frozen
Employees - Look up accounts, freeze and unfreeze user accounts send wires, add notes to accounts, search transactions, view activity log

There are two databases, a PostgreSQL database to handle users, transactions, and account information and a MongoDB database used for account notes and an employee activity log.
Two separate databases are used by request of the trainers to expose developers to a wider tech stack.

Tech stack

Java 17 and Maven.
PostgreSQL with JDBC (no ORM).
MongoDB with the sync driver.
jBCrypt for password hashing.
JUnit 5 and Mockito for tests.

Pre-requesites
JDK 17 or newer, Maven, a running PostgreSQL server and a running MongoDB server (local or Atlas).
Any database the user has to create by hand. The app creates the tables itself, but not the PostgreSQL database.

You will need the environment variables POSTGRES_URL, POSTGRES_USERNAME, POSTGRES_PASSWORD, and MONGODB_URI
The system has a hard coded mongoDB name as "company_data" but that can be changed as needed without modifying the functionality of the project
I would recommend you read these values from a .env file.

Build and run the system with mvn compile exec:java or the "run" command in your IDE Of choice on the App.java file.

The PostgreSQL tables, MongoDB collections, validators, and indexes are all created on the first run of the application.

There is a tool located at SampleDataSeeder.java to create a few accounts for demos, but this should not be used in more "real" production contexts
The sample data seeder does not generate automatically, and must be run specifically on its own. 
This can be run either with a maven command - mvn compile exec:java "-Dexec.mainClass=com.group14.tools.SampleDataSeeder"
Or by using the run tool from your IDE in the SampleDataSeeder.java file.

PROJECT STRUCTURE

The code is split into layers: the UI calls the services, the services call the DAOs, and the DAOs talk to the databases.

```
src/main/java/com/group14
├── App.java          Entry point: builds the ApplicationContext and starts the UI
├── config/           Reads settings, connects to PostgreSQL and MongoDB, creates tables, collections and indexes
├── dao/
│   ├── banking/      DAO interfaces for users, employees, accounts and transactions, plus TransactionFilter for history searches
│   ├── postgres/     JDBC implementations of those interfaces, the database transaction runner and SQL error translation
│   └── mongo/        DAOs for account notes and the activity log
├── model/            Account, Transaction, User, Employee and their enums; model/mongo holds the note and log documents
├── service/          Business rules: AuthService (register/login), AccountService (money movement, freezes, wires),
│                     ActivityService (notes and activity log), UserDataService (profile changes), Session, Validators
├── ui/               The command-line menus (UI) and input parsing (Parser)
├── exception/        The app's own exception types, all extending BankingException
└── tools/            SampleDataSeeder for demo data
```

The SQL schema is in src/main/resources/db/postgres/schema.sql. Tests are in src/test/java: unit tests sit next to the package they test, and integration tests that need live databases are in the integration package.

DATA MODEL

PostgreSQL holds everything involving money:

- users: customer logins (first and last name, unique username, bcrypt password hash)
- employees: employee logins, same columns as users
- accounts: balance, type (CHECKING or SAVINGS), status (ACTIVE, FROZEN or CLOSED), created and updated times
- user_accounts_join: links customers to the accounts they own
- transactions: one row per deposit, withdrawal, transfer or service fee, with the amount, the time, the destination account for transfers, and the employee who started it for wires and fees

The database enforces the main rules itself:

- A balance can never go below zero
- An account can only be closed once its balance is zero
- Only transfers have a destination account, and it must be a different account
- Transaction amounts must be greater than zero
- Amounts are stored as NUMERIC(19,4), up to 4 decimal places, and handled as BigDecimal in Java

MongoDB holds the employee records in the company_data database:

- account_notes: notes an employee writes about an account, with a category (GENERAL, CUSTOMER_CONTACT, COMPLAINT, FRAUD_CONCERN or ACCOUNT_STATUS), the text, the time and optional tags. Freezes and wires save their reason here automatically.
- activity_log_entries: a record of each employee action (FROZEN, UNFROZEN, CLOSED, WIRE_TRANSFER, SERVICE_FEE or NOTE_ADDED) with the employee and the time. Entries are deleted automatically after 2 years.

Both collections have validators, so documents with missing fields or unknown categories are rejected. The MongoDB documents refer to PostgreSQL rows by their account and employee IDs.

Design notes
Money is moved within a single transaction, that way it will either pass, taking money out of one account and putting it in another, or fail as a single unit. 
Money amounts use BigDecimal up to 4 spaces.
Passwords are salted and hashed with Bcrypt before storage within the DB.
A note and activity log entry are only included after the DB changes are saved.
Database errors are converted to internal exceptions.

A full test suite is included, with integration and unit tests. Mockito mocks the database objects so you should be cleared to just run the tests as it.

Known limitations -
THe system does not include any way to create employees in the application and all must be made via back-end. 
There is no calculation of interest.
In a theoretical environment where this was not a trianing project, these would be added in a future update.

Copyright (c) 2026 Matthew Miller and Oluwasijibomi Doherty

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.