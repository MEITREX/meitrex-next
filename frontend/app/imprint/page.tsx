import { LegalText } from "@/components/LegalText";
import { CONTACT_ADDRESS } from "@/src/contact";

export default function Imprint() {
  return (
    <LegalText title="Impressum">
      <p>Angaben gemäß § 5 TMG:</p>

      <p>
        Universität Stuttgart
        <br />
        Institut für Softwaretechnik (ISTE)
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
        Web:{" "}
        <a
          href="https://www.iste.uni-stuttgart.de/sqa/"
          target="_blank"
          rel="noreferrer"
        >
          https://www.iste.uni-stuttgart.de/sqa/
        </a>
      </p>

      <p>
        Gesetzlich vertreten durch:
        <br />
        den Rektor, Prof. Dr.-Ing. Peter Middendorf
      </p>

      <p>
        Verantwortlich für den Inhalt nach § 55 Abs. 2 RStV:
        <br />
        Niklas Meißner
        <br />
        Institut für Softwaretechnik (ISTE)
        <br />
        Universitätsstraße 38
        <br />
        70569 Stuttgart
        <br />
        E-Mail: <a href={`mailto:${CONTACT_ADDRESS}`}>{CONTACT_ADDRESS}</a>
        <br />
        Telefon: +49 711 685 60845
      </p>

      <p>
        <a href="/licenses.txt">Lizenzen der verwendeten Software</a>
      </p>
    </LegalText>
  );
}
