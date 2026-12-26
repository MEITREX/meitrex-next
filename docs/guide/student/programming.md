# Programming exercises

You write code on your computer and send it to MEITREX. MEITREX builds it, runs tests, and shows you the result.

![Programming exercise with the task, the rules and the result of the tests](/guide/programming-exercise.webp)

You need a computer for this. On a phone you can read the task and your results.

## Start

Read the task and the **Hand-in rules**. Then select **Start exercise**. You get a copy of the starting code that belongs
to you: other students can't see it.

There are up to two ways to work on it.

### On your own computer

You need [Git](https://git-scm.com/) and the tools for the programming language.

1. Select **Clone repository**, then **Show command and token**.
2. Run the command that is shown.
3. Git asks for a password. Paste the **token**. The password of your account doesn't work here.

The token is like a password for this one exercise. Don't share it. If you lose it, open the page again: you can always get
a valid one. **Revoke my tokens** makes all tokens for this exercise useless, for example if someone has seen yours.

### In the browser

If your installation has EduIDE, select **Open in EduIDE**. Your code opens in an editor in the browser and you install
nothing. Allow pop-ups for MEITREX if nothing happens.

## Hand in

Every push to the branch `main` is a hand-in:

```bash
git add .
git commit -m "Handle the empty list"
git push
```

Your code then waits for a free place, is built and tested. The page updates by itself, usually within a minute or two.

## Your result

| Result | Meaning |
|---|---|
| Tested | The tests ran. You see your points and which tests failed. |
| Build failed | Your code could not be built. The log says why. This counts, with 0 points. |
| Took too long | The program didn't end in time. Look for an endless loop. This counts, with 0 points. |
| System error | Not your fault, and it doesn't count. Select **Build again**. |
| Replaced | You pushed again before this one was built. It doesn't count. |

Select a failed test to see its message. If your course has the tutor, you can ask it about the test.

Tests can be hidden. The page then says how many hidden tests count, too. You see their results after the due date, once
nobody can hand in any more. Your hand-in that counts may be built once more for this. If that build fails, the results
that you had already stay as they were. The bell tells you when the results are there, and when your lecturer changes the
assessment later so that your points are different. The result of your own push you see here.

If your last push doesn't appear, select **My last push is missing**.

## Rules

The rules are on the page, because every exercise can have different ones:

- **Due date.** After this moment MEITREX refuses pushes. If you have more time than the others, the page says so.
- **Number of hand-ins.** There can be a limit, or each further hand-in costs points.
- **What counts.** Either your latest hand-in or your best one.

## When a push is refused

Git shows the reason after the word `remote:`.

| Reason | What to do |
|---|---|
| The token is not valid | Get a new one from the page of the exercise. |
| All hand-ins are used, or the due date has passed | You can't hand in any more. Ask your lecturer if you think this is wrong. |
| Only the branch `main` can be pushed | Merge your work into `main` and push that. |
| Files are too large, or too many | Remove what doesn't belong in the repository, such as build results. |
