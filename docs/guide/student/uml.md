# UML exercises

You draw a class diagram and hand it in. MEITREX can compare it with the task and give you feedback within minutes.

![UML exercise with the text of the diagram on the left and the drawing on the right](/guide/uml-exercise.webp)

## Draw

You need a larger screen: on a phone you only see a preview.

The editor has two parts. On one side is the text of the diagram, on the other side the drawing. When you change one, the
other follows. A new diagram starts with an example:

```text
classDiagram {
    class("Person") {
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

    Person -- Book
}
```

Change it, or delete it and begin with your own classes. Classes without a position lie on top of each other. Drag them
apart in the drawing: the editor then writes the positions into the text for you. If a class doesn't move, a line lies over the
place where you hold it. Take it somewhere else.

**Add Element** in the toolbar of the drawing lists what else you can add. The language is called HyLiMo; its
[documentation](https://hylimo.github.io/docs/docs.html) shows all elements.

Select **Save** to go on later. The page tells you when there are changes that are not saved.

## Submit

Select **Submit** when you are finished. You can't change this attempt afterwards. A diagram with a mistake in its text
can't be submitted; the editor marks the place.

What happens next depends on the exercise:

- It is graded **automatically**. You can leave the page and get a notification. An AI does this, so there can be mistakes.
  Your tutor can correct the result. If the points are marked as **provisional**, they count once a tutor has confirmed them.
- It is graded **by a tutor**. You get a notification then.

## Another attempt

The page says how many attempts you have. After an attempt you may have to wait until a date before you can start the next one.

Select **New attempt**, then start from scratch or copy your previous diagram and improve it. The attempt that you submitted
last counts.

If your lecturer allows it, **Show the solution** appears after you have submitted.
