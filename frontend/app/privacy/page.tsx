import { LegalText } from "@/components/LegalText";
import { CONTACT_ADDRESS } from "@/src/contact";

export default function Privacy() {
  return (
    <LegalText title="Datenschutzerklärung">
      {/* Verantwortlicher */}
      <h2>Verantwortlicher gemäß Art. 4 Nr. 7 DSGVO</h2>
      <p>
        Universität Stuttgart
        <br />
        Institut für Software Engineering (ISTE)
        <br />
        Abteilung Softwarequalität und -architektur
        <br />
        Universitätsstraße 38
        <br />
        70569 Stuttgart
        <br />
        Deutschland
      </p>
      <p>
        Telefon: +49 711 685 60845 (Niklas Meißner)
        <br />
        Web:{" "}
        <a
          href="https://www.iste.uni-stuttgart.de/sqa/"
          target="_blank"
          rel="noreferrer"
        >
          https://www.iste.uni-stuttgart.de/sqa/
        </a>
        <br />
        E-Mail: <a href={`mailto:${CONTACT_ADDRESS}`}>{CONTACT_ADDRESS}</a>
      </p>
      <p>
        Gesetzlich vertreten durch:
        <br />
        Rektor Prof. Dr.-Ing. Peter Middendorf
      </p>

      {/* Datenschutzbeauftragter */}
      <h2>Datenschutzbeauftragter</h2>
      <p>
        Universität Stuttgart
        <br />
        Datenschutzbeauftragter
        <br />
        Geschwister-Scholl-Str. 24b
        <br />
        70174 Stuttgart
        <br />
        Tel: +49 711 685-83687
        <br />
        E-Mail:{" "}
        <a href="mailto:datenschutzbeauftragter@uni-stuttgart.de">
          datenschutzbeauftragter@uni-stuttgart.de
        </a>
      </p>

      {/* Zweck der Verarbeitung */}
      <h2>Zweck der Verarbeitung</h2>
      <p>
        Die Webanwendung <strong>MEITREX</strong> dient der Erforschung und
        Erprobung einer gamifizierten und adaptiven Lernplattform im Rahmen
        eines wissenschaftlichen Projekts der Universität Stuttgart.
      </p>
      <p>
        Zur Nutzung der Anwendung werden personenbezogene Daten verarbeitet, um:
      </p>
      <ul>
        <li>individuelle Nutzerkonten bereitzustellen,</li>
        <li>Lernfortschritt, Motivation und Interaktionen zu analysieren,</li>
        <li>adaptive und personalisierte Lernempfehlungen bereitzustellen,</li>
        <li>
          die Kommunikation mit dem KI-Tutor und anderen Studierenden zu
          ermöglichen,
        </li>
        <li>
          die ordnungsgemäße Funktion, Sicherheit und wissenschaftliche
          Evaluation sicherzustellen.
        </li>
      </ul>

      {/* Verarbeitete Daten */}
      <h2>Folgende Daten werden erhoben und verarbeitet:</h2>
      <ul>
        <li>Benutzername</li>
        <li>Passwort (verschlüsselt gespeichert)</li>
        <li>
          Nutzungsstatistiken (bearbeitete Kapitel, Lernzeit, Aufgabenlösungen,
          XP-Daten)
        </li>
        <li>
          Interaktionen mit Gamification-Elementen (z. B. Quests, Achievements,
          Leaderboards)
        </li>
        <li>HEXAD-Spielertyp-Ergebnisse (bei freiwilliger Teilnahme)</li>
        <li>
          Interaktionen mit dem KI-Tutor (Chatverläufe anonymisiert zur
          Forschung)
        </li>
      </ul>

      {/* Empfänger */}
      <h2>Empfänger der Daten</h2>
      <p>
        Die Anwendung wird ausschließlich durch das Institut für Software
        Engineering (ISTE) der Universität Stuttgart betrieben. Der Zugriff auf
        personenbezogene Daten ist auf das verantwortliche Projektteam
        beschränkt. Eine Weitergabe personenbezogener Daten an Dritte erfolgt
        nicht, außer im Rahmen der technischen Bereitstellung der Plattform oder
        auf Grundlage gesetzlicher Verpflichtungen.
      </p>
      <p>
        Daten zu Drittanbieter-Integrationen (z. B. GitHub) werden
        ausschließlich zur Authentifizierung bei diesen Diensten genutzt.
      </p>

      {/* Rechtsgrundlage */}
      <h2>Rechtsgrundlage der Verarbeitung</h2>
      <ul>
        <li>
          Art. 6 Abs. 1 lit. a DSGVO – Einwilligung (z. B. bei Teilnahme an der
          Forschung)
        </li>
        <li>
          Art. 6 Abs. 1 lit. f DSGVO – berechtigtes Interesse an der
          Durchführung und Verbesserung des Forschungsprojekts
        </li>
      </ul>

      {/* Speicherdauer */}
      <h2>Speicherdauer</h2>
      <p>
        Die personenbezogenen Daten werden nur solange gespeichert, wie das
        Nutzerkonto aktiv ist. Nach Löschung des Kontos werden die zugehörigen
        Daten vollständig entfernt, sofern keine gesetzlichen
        Aufbewahrungsfristen entgegenstehen. Forschungsdaten können in
        anonymisierter Form länger aufbewahrt werden. Eine Löschung kann per
        E-Mail an <a href={`mailto:${CONTACT_ADDRESS}`}>{CONTACT_ADDRESS}</a>{" "}
        beantragt werden.
      </p>

      {/* Rechte */}
      <h2>Rechte der betroffenen Personen</h2>
      <ul>
        <li>Auskunft über gespeicherte Daten (Art. 15 DSGVO)</li>
        <li>Berichtigung unrichtiger Daten (Art. 16 DSGVO)</li>
        <li>Löschung („Recht auf Vergessenwerden“, Art. 17 DSGVO)</li>
        <li>Einschränkung der Verarbeitung (Art. 18 DSGVO)</li>
        <li>Datenübertragbarkeit (Art. 20 DSGVO)</li>
        <li>Widerspruch (Art. 21 DSGVO)</li>
        <li>Widerruf erteilter Einwilligungen (Art. 7 Abs. 3 DSGVO)</li>
      </ul>
      <p>
        Zur Wahrnehmung Ihrer Rechte wenden Sie sich bitte an{" "}
        <a href="mailto:datenschutzbeauftragter@uni-stuttgart.de">
          datenschutzbeauftragter@uni-stuttgart.de
        </a>
        .
      </p>

      {/* Beschwerderecht */}
      <h2>Beschwerderecht</h2>
      <p>
        Sie haben das Recht, sich bei der zuständigen Aufsichtsbehörde zu
        beschweren:
      </p>
      <p>
        Der Landesbeauftragte für den Datenschutz und die Informationsfreiheit
        Baden-Württemberg
        <br />
        Web:{" "}
        <a
          href="https://www.baden-wuerttemberg.datenschutz.de"
          target="_blank"
          rel="noreferrer"
        >
          https://www.baden-wuerttemberg.datenschutz.de
        </a>
      </p>

      {/* Änderung */}
      <h2>Änderung dieser Datenschutzerklärung</h2>
      <p>
        Diese Datenschutzerklärung kann bei Änderungen der Rechtslage oder der
        technischen Umsetzung aktualisiert werden. Bitte prüfen Sie regelmäßig
        die jeweils gültige Version auf dieser Website.
      </p>
    </LegalText>
  );
}
