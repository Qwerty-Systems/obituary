import { Link } from 'react-router-dom'

const features = [
  ['Their life, in order', 'Biography, family, education, work, milestones and funeral details each have their own space.'],
  ['Photos and video', 'Gather pictures into albums and choose the one that greets every visitor.'],
  ['One link, one QR code', 'They stay the same when you make corrections, so a printed programme never goes out of date.'],
  ['Tributes you control', 'Relatives leave messages without an account. You can approve each one before it appears.'],
  ['Privacy', 'Keep the page open to anyone with the link, or ask visitors for an access code.'],
  ['Help from family', 'Invite relatives to add to the story while you decide what gets published.'],
]

const questions = [
  ['Do visitors need an account?', 'No. They open the link or scan the QR code.'],
  ['What does it cost?', 'Writing a draft is free. You choose a package and pay with M-Pesa when you are ready to publish.'],
  ['Can I fix a mistake after publishing?', 'Yes. Edit the page at any time. The link and QR code do not change.'],
  ['What happens when the public period ends?', 'The page is hidden from the public but not deleted. You can extend it.'],
]

export default function Landing({ error, onSignIn, onSignUp }: { error?: string; onSignIn: () => void; onSignUp: () => void }) {
  return (
    <div className="landing">
      <nav>
        <strong>Digital Legacy</strong>
        <a href="#how">How it works</a>
        <a href="#questions">Questions</a>
        <button className="ghost" onClick={onSignIn}>Sign in</button>
      </nav>
      <section className="hero">
        <div>
          <h1>A place for their whole story</h1>
          <p>Build a memorial page for someone you love. Add their life, photos and funeral details, then share one link or QR code with family anywhere in the world.</p>
          {error && <p className="error" role="alert">{error}</p>}
          <button onClick={onSignUp}>Start a memorial</button>
          <a className="text-link" href="#how">See how it works</a>
          <p className="muted">Drafting is free. You pay when you publish.</p>
        </div>
        <figure>
          <div className="keepsake">
            <div className="portrait" aria-hidden="true" />
            <h2>Grace Wanjiru</h2>
            <p>1948 to 2026</p>
            <p className="muted">Teacher, gardener, grandmother of nine.</p>
          </div>
          <figcaption>An example memorial page</figcaption>
        </figure>
      </section>
      <section id="how">
        <h2>How it works</h2>
        <ol className="steps">
          <li><h3>Write</h3><p>Choose a design and fill in their life at your own pace. Family members can help.</p></li>
          <li><h3>Publish</h3><p>Preview the page, pay with M-Pesa and get its permanent link and QR code.</p></li>
          <li><h3>Share and keep</h3><p>Send it by WhatsApp, SMS or email, print the code on the programme, and archive it for later years.</p></li>
        </ol>
      </section>
      <section>
        <h2>More than a day in the paper</h2>
        <p>A newspaper notice runs once, with little room for words or photographs. A memorial page can be corrected at any time, holds photos and video, and lets relatives abroad leave a tribute without creating an account.</p>
      </section>
      <section>
        <h2>What a memorial holds</h2>
        <div className="features">
          {features.map(([title, text]) => <article key={title}><h3>{title}</h3><p>{text}</p></article>)}
        </div>
      </section>
      <section id="questions">
        <h2>Common questions</h2>
        {questions.map(([q, a]) => <details key={q}><summary>{q}</summary><p>{a}</p></details>)}
      </section>
      <section className="closing">
        <h2>Begin while the memories are close</h2>
        <p>Save as you go and come back whenever you are ready.</p>
        <button onClick={onSignUp}>Start a memorial</button>
      </section>
      <footer><Link to="/terms">Terms</Link><Link to="/privacy">Privacy</Link></footer>
    </div>
  )
}
