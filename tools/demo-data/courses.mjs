/*
 * The content of the demo. Names are keys: an element that exists under its name is left alone.
 *
 * In cloze questions, [[term]] is a blank with the answer "term". In choices, the answers that start with "+" are correct.
 * `progress` lists what a student has finished, in an order in which the stages open.
 */

const media = (name, pages, video) => ({ type: "MEDIA", name, pages, video });
const quiz = (name, skill, questions, drawn) => ({ type: "QUIZ", name, skill, questions, drawn });
/** `known`: the student has learned only the first cards, and knew those that are true. */
const flashcards = (name, skill, cards, known) => ({ type: "FLASHCARDS", name, skill, skillType: "REMEMBER", cards, known });
const sheet = (name, details) => ({ type: "SHEET", name, skillType: "APPLY", ...details });
const submission = (name, details) => ({ type: "SUBMISSION", name, skillType: "CREATE", ...details });
const uml = (name, details) => ({ type: "UML_EXERCISE", name, skillType: "CREATE", ...details });
const programming = (name, details) => ({ type: "PROGRAMMING", name, skillType: "APPLY", ...details });

const choice = (text, answers, hint) => ({ kind: "choice", text, answers, hint });
const cloze = (text, wrong) => ({ kind: "cloze", text, wrong });
const pairs = (text, associations) => ({ kind: "pairs", text, associations });
const exact = (text, answers) => ({ kind: "exact", text, answers });
const number = (text, answer, tolerance) => ({ kind: "number", text, answer, tolerance });
const open = (text, solution) => ({ kind: "open", text, solution });

// every class needs a position, otherwise they all lie on top of each other
const DIAGRAMS = {
  first: `classDiagram {
    class("Reader") {
        public {
            name : string
        }
    } layout {
        pos = apos(0, 0)
    }
    class("Book") {
        public {
            title : string
        }
    } layout {
        pos = apos(400, 0)
    }
    Reader -- Book
}`,
  second: `classDiagram {
    class("Reader") {
        public {
            name : string
        }
    } layout {
        pos = apos(0, 0)
    }
    class("Loan") layout {
        pos = apos(400, 0)
    }
    class("Book") layout {
        pos = apos(800, -75)
    }
    class("Film") layout {
        pos = apos(800, 75)
    }
    Reader -- Loan
    Loan --> Book
    Loan --> Film
}`,
  solution: `classDiagram {
    class("Reader") {
        public {
            name : string
        }
    } layout {
        pos = apos(0, 0)
    }
    class("Loan") {
        public {
            dueDate : Date
            extend() : boolean
        }
    } layout {
        pos = apos(400, 0)
    }
    class("Medium") {
        public {
            title : string
        }
    } layout {
        pos = apos(800, 0)
    }
    class("Book") {
        public {
            isbn : string
        }
    } layout {
        pos = apos(600, 150)
    }
    class("Film") layout {
        pos = apos(1000, 150)
    }
    Book extends Medium with {
        over = start(0.75).axisAligned(-0.5, end(0.25))
    }
    Film extends Medium with {
        over = start(0.75).axisAligned(-0.5, end(0.25))
    }
    Reader -- Loan
    Loan --> Medium
}`,
};

const SEARCHES = {
  crashes: `def index_of(numbers: list[int], value: int) -> int:
    """Return the index of value in the ascending list numbers, or -1 if it is not there."""
    return numbers.index(value)
`,
  correct: `def index_of(numbers: list[int], value: int) -> int:
    """Return the index of value in the ascending list numbers, or -1 if it is not there."""
    low, high = 0, len(numbers)
    while low < high:
        middle = (low + high) // 2
        if numbers[middle] < value:
            low = middle + 1
        else:
            high = middle
    return low if low < len(numbers) and numbers[low] == value else -1
`,
};

export const courses = [
  {
    title: "Software Engineering Fundamentals",
    description:
      "From the first conversation with a customer to a tested product: requirements, design and testing, explained with one running example, the booking system of a city library.",
    tutors: ["tutor"],
    students: ["student1", "student2"],
    chapters: [
      {
        title: "Requirements",
        description: "What should be built, for whom, and how do we know that we understood it?",
        startsInDays: -21,
        sections: [
          {
            name: "Asking the right questions",
            stages: [
              [
                media("Introduction to requirements", [
                  { title: "Requirements", lines: ["What should the system do, for whom, and why?", "Running example: the booking system of a city library"] },
                  { title: "Two kinds of requirements", lines: ["Functional: a reader can reserve a book that is on loan.", "Quality: a search takes less than one second.", "Both must be verifiable."] },
                  { title: "Where they come from", lines: ["Interviews with readers and librarians", "Observation at the counter", "Laws, existing systems, support tickets"] },
                  { title: "A user story", lines: ["As a reader, I want to reserve a book that is on loan,", "so that I am told when I can collect it.", "", "Acceptance: a mail is sent within an hour after the return."] },
                ]),
                quiz("Kinds of requirements", "Requirements elicitation", [
                  choice(
                    "Which of these are quality requirements of the library system?",
                    [
                      "+The search answers within one second for 95 % of all requests.",
                      "+The system can be operated with a keyboard only.",
                      "Readers can extend a loan twice.",
                      "Librarians can block a reader's account.",
                    ],
                    "Quality requirements describe how well something is done, not what is done.",
                  ),
                  cloze(
                    "A requirement that describes what the system does is called [[functional]]. Every requirement should be [[verifiable]], so that one can decide whether it is met.",
                    ["technical", "optional"],
                  ),
                  pairs("Match each technique with the situation it fits best.", [
                    ["Interview", "Understanding the goals of a single stakeholder"],
                    ["Observation", "Finding steps that experts no longer mention"],
                    ["Questionnaire", "Asking several hundred readers"],
                  ]),
                ]),
              ],
              [
                flashcards("Vocabulary of requirements", "Requirements elicitation", [
                  ["Stakeholder", "A person or organisation that influences the system or is affected by it"],
                  ["User story", "A short description of a need from the view of a user: role, goal and benefit"],
                  ["Acceptance criterion", "A condition that must hold for a story to count as done"],
                  ["Scope", "What belongs to the system and what deliberately does not"],
                ], [true, false]),
              ],
              [
                quiz("Writing user stories", "Requirements elicitation", [
                  choice(
                    "Which of these is a complete user story?",
                    [
                      "+As a librarian, I want to see overdue loans so that I can remind the readers.",
                      "The system must use a relational database.",
                      "As a reader, I want a button.",
                    ],
                    "Look for role, goal and benefit.",
                  ),
                  open(
                    "Write an acceptance criterion for this story: As a reader, I want to extend a loan so that I can finish the book.",
                    "For example: a loan can be extended twice by 14 days each, unless somebody else has reserved the book.",
                  ),
                ]),
              ],
            ],
          },
        ],
        more: [
          media("Interview guide for the library", [
            { title: "Interview guide", lines: ["1. What does a normal day at the counter look like?", "2. What went wrong last week?", "3. What do readers ask most often?", "4. What must never happen?"] },
          ]),
        ],
      },
      {
        title: "Design",
        description: "How to divide a system so that people can understand and change its parts.",
        startsInDays: -10,
        sections: [
          {
            name: "Modules and their relations",
            stages: [
              [
                media("Coupling and cohesion", [
                  { title: "Why divide a system?", lines: ["People can only keep a few things in mind.", "Good modules hide decisions that are likely to change."] },
                  { title: "Cohesion", lines: ["How closely do the parts of one module belong together?", "High cohesion: Loan knows everything about due dates."] },
                  { title: "Coupling", lines: ["How much must one module know about another?", "Low coupling: Search does not notice when Loan changes its tables."] },
                ]),
                quiz("Good modules", "Software design", [
                  choice("What do we want?", ["+High cohesion and low coupling", "High cohesion and high coupling", "Low cohesion and low coupling", "Low cohesion and high coupling"]),
                  exact("Which principle says that a module should hide its design decisions behind an interface? (two words)", ["information hiding"]),
                  open(
                    "The class LibraryManager sends mails, computes fees and stores readers. Explain in two sentences what is wrong with it.",
                    "Its cohesion is low, because three unrelated tasks live in one class. Each of them changes for different reasons, so every change risks breaking the others.",
                  ),
                ]),
              ],
            ],
          },
          {
            name: "Drawing a design",
            stages: [
              [
                uml("Class diagram of the library", {
                  description:
                    "<p>Draw a class diagram with <strong>readers</strong>, <strong>loans</strong>, <strong>books</strong> and <strong>films</strong>. Books and films are media. A reader can have any number of loans, each of one medium.</p>",
                  totalPoints: 10,
                  solution: DIAGRAMS.solution,
                  attempts: {
                    student1: [
                      { diagram: DIAGRAMS.first, submitted: true, points: 3, comment: "<p>A good start, but films and the loan itself are missing. When is a book due?</p>" },
                      { diagram: DIAGRAMS.solution, submitted: true, points: 9, comment: "<p>Very good. Only the multiplicity at the medium is missing.</p>" },
                    ],
                    student2: [
                      { diagram: DIAGRAMS.second, submitted: true },
                      { diagram: DIAGRAMS.first, submitted: false },
                    ],
                  },
                }),
              ],
            ],
          },
          {
            name: "Design patterns",
            stages: [
              [
                flashcards("Four patterns to know", "Design patterns", [
                  ["Observer", "Objects are informed about changes of another object without that object knowing them"],
                  ["Strategy", "An algorithm becomes an object and can be exchanged at runtime"],
                  ["Adapter", "Translates the interface of a class into the one that clients expect"],
                  ["Decorator", "Adds behaviour to an object by wrapping it in another one with the same interface"],
                ]),
                quiz("Patterns in the library", "Design patterns", [
                  pairs("Which pattern solves which problem?", [
                    ["Observer", "Several displays show the number of free seats"],
                    ["Strategy", "Fees are computed differently for children and adults"],
                    ["Adapter", "A bought scanner library has an unsuitable interface"],
                  ]),
                  cloze("In the [[Observer]] pattern, the subject calls a method of all its registered [[observers]].", ["Strategy", "adapters"]),
                ]),
              ],
            ],
          },
        ],
      },
      {
        title: "Testing",
        description: "Finding mistakes before the users do, with as few tests as possible.",
        startsInDays: -2,
        sections: [
          {
            name: "Choosing test cases",
            stages: [
              [
                media("Equivalence classes and boundaries", [
                  { title: "Testing everything is impossible", lines: ["Two 32-bit numbers have 2^64 combinations.", "So we choose inputs that represent many others."] },
                  { title: "Equivalence classes", lines: ["The fee is free up to 14 days, then 1 euro up to 28 days, then 5 euros.", "Classes: 0-14, 15-28, 29 and more, and negative numbers"] },
                  { title: "Boundaries", lines: ["Mistakes gather at the borders: use 14, 15, 28 and 29."] },
                ], "boundary-values.mp4"),
                quiz("Test case design", "Testing", [
                  number(
                    "Loans are free up to 14 days, cost 1 euro up to 28 days and 5 euros after that. Into how many equivalence classes do the valid durations (0 days and more) fall?",
                    3,
                    0.1,
                  ),
                  choice("Which durations are boundary values of that rule?", ["+14 days", "+15 days", "+28 days", "20 days"]),
                  exact("What do we call a test that is repeated after a change to make sure that everything still works? (one word before 'test')", ["regression"]),
                ]),
              ],
              [
                flashcards("Levels of testing", "Testing", [
                  ["Unit test", "Checks a single class or function on its own"],
                  ["Integration test", "Checks how several parts work together, for example code and database"],
                  ["System test", "Checks the whole system from the outside"],
                  ["Acceptance test", "Checks with the customer whether the system does what was agreed"],
                ]),
              ],
            ],
          },
          {
            name: "Exercises",
            stages: [
              [
                submission("Test plan for the library", {
                  daysLeft: 14,
                  skill: "Testing",
                  tasks: [["Test cases", 10], ["Reasons for your choice", 5]],
                  sheet: [{ title: "Test plan", lines: ["1. Write ten test cases for the fees of the library.", "2. Explain in half a page why you chose them.", "", "Hand in one PDF file."] }],
                  solutions: {
                    student1: { pages: [{ title: "Test plan by Sam", lines: ["0 days: free", "14 days: free", "15 days: 1 euro", "28 days: 1 euro", "29 days: 5 euros"] }], scores: [8, 4] },
                    student2: { pages: [{ title: "Test plan by Sofia", lines: ["10 days: free", "20 days: 1 euro", "50 days: 5 euros"] }] },
                  },
                }),
              ],
              [
                sheet("Exercise sheet 1", {
                  kind: "EXERCISE_SHEET",
                  skill: "Testing",
                  description: "Hand in on paper at the beginning of the tutorial.",
                  exercises: [
                    { credits: 6, parts: [] },
                    { credits: 9, parts: [4, 3, 2] },
                    { credits: 5, parts: [] },
                  ],
                  // in the order 1, 2a, 2b, 2c, 3
                  grades: { student1: [5, 4, 2, 1.5, 4], student2: [3, 2] },
                }),
              ],
            ],
          },
        ],
        more: [
          programming("Binary search in Python", {
            shortName: "binary-search",
            language: "python-pytest",
            credits: 10,
            problem:
              "# Binary search\n\nImplement `index_of` in `src/binary_search.py`. It returns the position of `value` in the ascending list `numbers`, or `-1` if it is not there.\n\n- Do not look at every element: halve the range in each step.\n- Think of the **boundaries**: an empty list, the first and the last element.",
            pushes: {
              student1: [
                { file: "src/binary_search.py", message: "Search the list", content: SEARCHES.crashes },
                { file: "src/binary_search.py", message: "Handle values that are missing", content: SEARCHES.correct },
              ],
              student2: [{ file: "src/binary_search.py", message: "First attempt", content: SEARCHES.crashes }],
            },
          }),
        ],
      },
      {
        title: "Maintenance",
        description: "Most of the work on a system is done after its first release.",
        startsInDays: 7,
        sections: [
          {
            name: "Changing old code",
            stages: [
              [
                media("Refactoring in small steps", [
                  { title: "Refactoring", lines: ["Changes the structure of the code, but not what it does.", "Run the tests after every step."] },
                  { title: "Smells", lines: ["Long methods, duplicated code, lists of parameters that belong together"] },
                ]),
              ],
              [
                flashcards("Kinds of maintenance", "Maintenance", [
                  ["Corrective", "Repairs mistakes"],
                  ["Adaptive", "Follows changes of the environment, for example a new operating system"],
                  ["Perfective", "Improves the system for its users"],
                  ["Preventive", "Makes later changes easier"],
                ]),
              ],
            ],
          },
        ],
      },
    ],
    threads: [
      {
        title: "Is 'easy to use' a requirement?",
        about: "Kinds of requirements",
        by: "student1",
        text: "<p>In our interview the librarian said that the system must be <strong>easy to use</strong>. Can I write that down as a quality requirement?</p>",
        answers: [
          { by: "student2", text: "<p>I would not, because nobody can check it.</p>" },
          {
            by: "tutor",
            accepted: true,
            text: "<p>Not as it stands. Make it verifiable, for example: <em>new employees can lend a book without help after ten minutes of training</em>.</p>",
          },
        ],
      },
      {
        title: "Strategy or just an if?",
        about: "Four patterns to know",
        by: "student2",
        text: "<p>There are only two kinds of fees. Is the strategy pattern worth it, or is this enough?</p><pre><code class=\"language-java\">return reader.isChild() ? 0 : fee(days);</code></pre>",
        answers: [{ by: "student1", text: "<p>I would keep the <code>if</code> until there is a third kind.</p>" }],
      },
      {
        title: "Consultation hour moved to Thursday",
        by: "lecturer",
        info: true,
        text: "<p>This week's consultation takes place on <strong>Thursday at 14:00</strong>.</p>",
        answers: [],
      },
    ],
    progress: {
      student1: ["Introduction to requirements", "Kinds of requirements", "Vocabulary of requirements", "Coupling and cohesion"],
      student2: ["Introduction to requirements"],
    },
  },
  {
    title: "DevOps and Software Quality",
    description: "How teams deliver often without breaking things: version control, continuous integration, reviews and measurements.",
    tutors: [],
    students: ["student1", "student2"],
    chapters: [
      {
        title: "Version control with Git",
        description: "Commits, branches and merges, and what they mean for teamwork.",
        startsInDays: -14,
        sections: [
          {
            name: "Working with branches",
            stages: [
              [
                media("Git in ten minutes", [
                  { title: "Git", lines: ["A commit is a snapshot of all files with a pointer to its parents.", "A branch is only a name for a commit."] },
                  { title: "Daily work", lines: ["git switch -c reserve-books", "git add -p", "git commit", "git push"] },
                  { title: "Merge or rebase?", lines: ["Merge keeps the history as it happened.", "Rebase rewrites it, so only do it with commits nobody else has."] },
                ]),
                quiz("Commits and branches", "Version control", [
                  choice("What is a branch in Git?", ["+A movable name for a commit", "A copy of all files", "A list of changed lines", "A second repository"]),
                  exact("Which Git command shows who changed each line of a file last? (one word after 'git')", ["blame", "annotate"]),
                  cloze("A merge commit has at least [[two]] parents. Commits that others already use should not be changed with [[rebase]].", ["one", "fetch"]),
                ]),
              ],
              [
                flashcards("Git commands", "Version control", [
                  ["git fetch", "Downloads new commits without touching the working directory"],
                  ["git stash", "Puts uncommitted changes aside"],
                  ["git bisect", "Finds the commit that introduced a bug by binary search"],
                  ["git revert", "Creates a commit that undoes another one"],
                ]),
              ],
            ],
          },
        ],
      },
      {
        title: "Continuous integration",
        description: "Every change is built and tested, automatically and quickly.",
        startsInDays: -4,
        sections: [
          {
            name: "A useful pipeline",
            stages: [
              [
                quiz("Pipelines", "Continuous integration", [
                  choice(
                    "In which order should a pipeline run its steps?",
                    ["+Fast checks first, slow ones later", "Slow checks first, fast ones later", "The order does not matter", "Deployment first, tests later"],
                    "Think about how long a developer waits for the first bad news.",
                  ),
                  number("A pipeline has three steps of 4 minutes each. Two of them can run in parallel after the first one. How many minutes does it take?", 8, 0.1),
                  open(
                    "Tests sometimes fail without a change in the code. Why is that dangerous, and what would you do?",
                    "People get used to ignoring red builds and miss real mistakes. Flaky tests should be repaired or removed at once, and their cause (time, order, shared state) should be found.",
                  ),
                ], 2),
              ],
            ],
          },
        ],
        more: [
          sheet("Midterm test", {
            kind: "PHYSICAL_TEST",
            skill: "Continuous integration",
            description: "Written test in the lecture hall, 45 minutes, no notes.",
            exercises: [],
            totalCredits: 30,
            grades: { student1: [24.5] },
          }),
        ],
      },
      {
        title: "Measuring quality",
        description: "What metrics tell us, and what they hide.",
        startsInDays: 7,
        sections: [
          {
            name: "Coverage and complexity",
            stages: [
              [
                flashcards("Metrics", "Software quality", [
                  ["Statement coverage", "The share of statements that are executed by the tests"],
                  ["Cyclomatic complexity", "The number of independent paths through a function"],
                  ["Technical debt", "The later extra work caused by a quick solution today"],
                ]),
              ],
            ],
          },
        ],
      },
    ],
    threads: [
      {
        title: "Rebase before or after the review?",
        about: "Commits and branches",
        by: "student1",
        text: "<p>My branch is behind <code>main</code>. Should I rebase it while somebody is reviewing?</p>",
        answers: [{ by: "lecturer", accepted: true, text: "<p>Better wait: after a rebase the reviewer can no longer see what is new since the last round.</p>" }],
      },
    ],
    progress: { student1: ["Git in ten minutes", "Commits and branches", "Git commands"], student2: [] },
  },
  {
    title: "Scientific Writing for Engineers",
    description: "A quiet course without games, forum and assistant: read, write, revise. It shows how a course looks with most features switched off.",
    tutors: ["tutor"],
    students: ["student1", "student2"],
    chapters: [
      {
        title: "Structure of a paper",
        description: "What belongs where, and why readers expect it there.",
        startsInDays: -7,
        sections: [
          {
            name: "From question to conclusion",
            stages: [
              [
                media("The parts of a paper", [
                  { title: "The parts of a paper", lines: ["Introduction: which question, and why does it matter?", "Method: how did we look for the answer?", "Results: what did we find?", "Discussion: what does it mean, and what not?"] },
                ]),
              ],
              [
                quiz("What belongs where?", "Scientific writing", [
                  pairs("Match the sentence with the section.", [
                    ["Introduction", "It is unknown whether code reviews find security problems."],
                    ["Method", "We compared 40 projects over two years."],
                    ["Results", "Reviewed projects had 30 % fewer reported problems."],
                  ]),
                ]),
              ],
            ],
          },
        ],
      },
    ],
    threads: [],
    progress: { student1: ["The parts of a paper"] },
    settings: {
      "gamification.enabled": false,
      "reward.scoreboard.enabled": false,
      "media.forum.enabled": false,
      "content.stages.inOrder": false,
      "content.repetition.enabled": false,
      "ai.tutor.enabled": false,
      "programming.enabled": false,
      "course.self-enrollment.enabled": false,
    },
  },
];

/** Agreement from 1 to 7 with the two statements of each player type. */
export const player = {
  name: "student1",
  survey: {
    PHILANTHROPIST_1: 6,
    PHILANTHROPIST_4: 6,
    SOCIALISER_2: 5,
    SOCIALISER_4: 4,
    ACHIEVER_2: 7,
    ACHIEVER_4: 6,
    PLAYER_2: 5,
    PLAYER_4: 6,
    FREE_SPIRIT_1: 5,
    FREE_SPIRIT_3: 4,
    DISRUPTOR_3: 2,
    DISRUPTOR_4: 1,
  },
  item: { id: "5db81920-0ab8-4ffd-aa79-2e5d2f3be9e3", name: "Ocean Breeze", price: 1000 },
};
